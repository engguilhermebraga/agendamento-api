package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.security.LimiteDeLogin;
import com.guilhermebraga.agendamento_api.security.LimitesDoPortal;
import com.guilhermebraga.agendamento_api.security.TrocaDeDonoDaSessao;
import com.guilhermebraga.agendamento_api.service.AgendamentoService;
import com.guilhermebraga.agendamento_api.service.ClienteService;
import com.guilhermebraga.agendamento_api.service.ProfissionalService;
import com.guilhermebraga.agendamento_api.service.SenhaDoPortal;
import com.guilhermebraga.agendamento_api.service.ServicoService;
import com.guilhermebraga.agendamento_api.dto.request.ClienteRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Controller do portal — home, identificação e cadastro do cliente.
 *
 * @author Guilherme Braga
 */
@Controller
@RequestMapping("/portal")
@Slf4j
@RequiredArgsConstructor
public class PortalHomeController {

    private final ClienteService clienteService;
    private final ServicoService servicoService;
    private final ProfissionalService profissionalService;
    private final AgendamentoService agendamentoService;
    private final Validator validator;
    private final LimitesDoPortal limites;
    private final TrocaDeDonoDaSessao trocaDeDonoDaSessao;

    /** Nome do atributo de sessão do fluxo de agendamento (@SessionAttributes do PortalAgendamentoController). */
    static final String AGENDAMENTO_EM_ANDAMENTO = "novoAgendamento";

    /**
     * Página inicial do portal.
     * Se o cliente não está logado, redireciona para identificação.
     */
    @GetMapping
    public String home(HttpSession session, Model model) {
        Cliente cliente = (Cliente) session.getAttribute("clienteLogado");
        if (cliente == null) {
            return "portal/identificacao";
        }

        model.addAttribute("titulo", "Início");
        model.addAttribute("menuAtivo", "home");
        model.addAttribute("totalServicos", servicoService.listarTodos().size());
        model.addAttribute("totalProfissionais", profissionalService.listarTodos().size());
        model.addAttribute("meusAgendamentos", agendamentoService.listarPorCliente(cliente.getId()).size());
        return "portal/home";
    }

    /**
     * Catálogo de serviços disponíveis.
     */
    @GetMapping("/servicos")
    public String servicos(HttpSession session, Model model) {
        Cliente cliente = (Cliente) session.getAttribute("clienteLogado");
        if (cliente == null) return "redirect:/portal";

        model.addAttribute("servicos", servicoService.listarTodos());
        model.addAttribute("menuAtivo", "servicos");
        return "portal/servicos";
    }

    /**
     * Endereço do antigo fluxo de agendamento (wizard), removido. Mantido só para quem
     * tiver o link salvo cair no fluxo atual em vez de um 404.
     */
    @GetMapping("/step1")
    public String fluxoAntigo() {
        return "redirect:/portal/agendar/servico";
    }

    /**
     * Mesma página com o aviso de muitas tentativas, status 429 (Too Many Requests) e o cabeçalho
     * Retry-After em segundos.
     */
    static String muitasTentativas(Duration espera, String view, HttpServletResponse response, Model model) {
        LimiteDeLogin.marcarMuitasTentativas(response, espera);
        model.addAttribute("mensagemErro", LimiteDeLogin.mensagem(espera));
        return view;
    }

    /**
     * Login por e-mail + senha (BCrypt), com limite de senhas erradas por IP e por e-mail.
     */
    @PostMapping("/login")
    public String login(@RequestParam String email,
                        @RequestParam String senha,
                        HttpServletRequest request,
                        HttpServletResponse response,
                        HttpSession session,
                        RedirectAttributes redirect,
                        Model model) {
        String ip = request.getRemoteAddr();
        Optional<Duration> espera = limites.tentarLogin(ip, email);
        if (espera.isPresent()) {
            return muitasTentativas(espera.get(), "portal/identificacao", response, model);
        }
        Cliente cliente = clienteService.autenticarPorEmailESenha(email, senha);
        if (cliente == null) {
            redirect.addFlashAttribute("mensagemErro", "E-mail ou senha inválidos.");
            return "redirect:/portal";
        }
        limites.loginAceito(ip, email);
        // Novo id de sessão (evita fixação de sessão) e novo token CSRF ao autenticar
        trocaDeDonoDaSessao.trocar(request, response);
        session.removeAttribute(AGENDAMENTO_EM_ANDAMENTO); // nada do cliente anterior neste navegador
        session.setAttribute("clienteLogado", cliente);
        redirect.addFlashAttribute("mensagemSucesso", "Bem-vindo(a), " + cliente.getNome() + "!");
        return "redirect:/portal";
    }

    /**
     * Exibe formulário de cadastro.
     */
    @GetMapping("/cadastro")
    public String exibirCadastro() {
        return "portal/cadastro";
    }

    /**
     * Processa o cadastro do cliente e faz login automático. Contam no limite por IP os cadastros
     * feitos e os recusados por e-mail ou CPF já existente; erro de digitação não conta.
     */
    @PostMapping("/cadastro")
    public String cadastrar(@RequestParam String nome,
                            @RequestParam String email,
                            @RequestParam String telefone,
                            @RequestParam String cpf,
                            @RequestParam String senha,
                            @RequestParam String confirmarSenha,
                            HttpServletRequest request,
                            HttpServletResponse response,
                            HttpSession session,
                            RedirectAttributes redirect,
                            Model model) {
        String ip = request.getRemoteAddr();
        Optional<Duration> espera = limites.tentarCadastro(ip);
        if (espera.isPresent()) {
            return muitasTentativas(espera.get(), "portal/cadastro", response, model);
        }
        try {
            SenhaDoPortal.validar(senha, confirmarSenha);
        } catch (BusinessException e) {
            limites.cadastroComErroDeDigitacao(ip);
            model.addAttribute("mensagemErro", e.getMessage());
            return "portal/cadastro";
        }
        // Mesmas regras do cadastro pela API e pelo painel (ClienteRequest): CPF com 11 dígitos,
        // e-mail válido, tamanhos máximos das colunas
        ClienteRequest dados = ClienteRequest.builder()
                .nome(nome.trim()).email(email.trim()).telefone(telefone.trim()).cpf(cpf.trim()).build();
        Set<ConstraintViolation<ClienteRequest>> erros = validator.validate(dados);
        if (!erros.isEmpty()) {
            limites.cadastroComErroDeDigitacao(ip);
            model.addAttribute("mensagemErro", erros.stream().map(ConstraintViolation::getMessage)
                    .sorted().collect(Collectors.joining(" ")));
            return "portal/cadastro";
        }
        try {
            Cliente cliente = clienteService.criarPeloPortal(dados.getNome(), dados.getEmail(),
                    dados.getTelefone(), dados.getCpf(), senha);
            trocaDeDonoDaSessao.trocar(request, response);
            session.removeAttribute(AGENDAMENTO_EM_ANDAMENTO);
            session.setAttribute("clienteLogado", cliente);
            redirect.addFlashAttribute("mensagemSucesso", "Cadastro realizado com sucesso! Bem-vindo(a), " + cliente.getNome() + "!");
            return "redirect:/portal";
        } catch (BusinessException e) {
            // E-mail ou CPF já existente: mensagem genérica (ClienteService.CADASTRO_RECUSADO_NO_PORTAL),
            // sem o dado digitado. Conta no limite por IP: não chama cadastroComErroDeDigitacao
            model.addAttribute("mensagemErro", e.getMessage());
            return "portal/cadastro";
        } catch (DataIntegrityViolationException e) {
            // Dois cadastros com o mesmo e-mail ou CPF ao mesmo tempo: os dois passam pela checagem e o
            // banco recusa o segundo. Mesma resposta do duplicado; a mensagem do banco traz o valor
            // duplicado, por isso só o tipo do erro vai para o log (o detalhe, em DEBUG)
            log.warn("Cadastro pelo portal recusado pelo banco ({})", e.getMostSpecificCause().getClass().getSimpleName());
            log.debug("Detalhe da violação de integridade", e);
            model.addAttribute("mensagemErro", ClienteService.CADASTRO_RECUSADO_NO_PORTAL);
            return "portal/cadastro";
        }
    }

    /**
     * Logout — tira só o cliente da sessão. Painel e portal dividem a mesma sessão HTTP;
     * invalidá-la inteira derrubaria também o login do admin. O id da sessão e o token CSRF são
     * trocados ({@link TrocaDeDonoDaSessao}): um formulário aberto antes de sair não vale depois.
     */
    @PostMapping("/logout")
    public String logout(HttpServletRequest request, HttpServletResponse response, HttpSession session) {
        session.removeAttribute("clienteLogado");
        // O agendamento pela metade (@SessionAttributes do fluxo) também sai: o próximo cliente
        // no mesmo navegador não pode ver nem confirmar as escolhas deste
        session.removeAttribute(AGENDAMENTO_EM_ANDAMENTO);
        trocaDeDonoDaSessao.trocar(request, response);
        return "redirect:/portal";
    }
}
