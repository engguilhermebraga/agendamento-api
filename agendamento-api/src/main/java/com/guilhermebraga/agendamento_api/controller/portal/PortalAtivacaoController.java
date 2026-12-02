package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.security.LimitesDoPortal;
import com.guilhermebraga.agendamento_api.security.TrocaDeDonoDaSessao;
import com.guilhermebraga.agendamento_api.service.AtivacaoPortalService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Duration;
import java.util.Optional;

/**
 * Ativação da conta do portal pelo link que a clínica envia: o cliente define a senha e já entra.
 * Links inválidos contam no limite por IP (o código tem 256 bits; o limite só tira o sentido de tentar).
 */
@Controller
@RequestMapping("/portal/ativar")
@RequiredArgsConstructor
public class PortalAtivacaoController {

    private static final String VIEW = "portal/ativar";

    private final AtivacaoPortalService ativacaoPortalService;
    private final LimitesDoPortal limites;
    private final TrocaDeDonoDaSessao trocaDeDonoDaSessao;

    /** O endereço desta página carrega o código: não pode ir para outros sites no cabeçalho Referer. */
    @ModelAttribute
    void semReferer(HttpServletResponse response) {
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @GetMapping
    public String formulario(@RequestParam(required = false) String token,
                             HttpServletRequest request,
                             HttpServletResponse response,
                             Model model) {
        String ip = request.getRemoteAddr();
        Optional<Duration> espera = limites.tentarAtivacao(ip);
        if (espera.isPresent()) {
            return PortalHomeController.muitasTentativas(espera.get(), VIEW, response, model);
        }
        Optional<Cliente> cliente = ativacaoPortalService.clienteDoLink(token);
        if (cliente.isEmpty()) {
            model.addAttribute("mensagemErro", AtivacaoPortalService.LINK_INVALIDO);
            return VIEW;
        }
        limites.ativacaoValida(ip);
        prepararFormulario(model, token, cliente.get());
        return VIEW;
    }

    @PostMapping
    public String ativar(@RequestParam(required = false) String token,
                         @RequestParam(defaultValue = "") String senha,
                         @RequestParam(defaultValue = "") String confirmarSenha,
                         HttpServletRequest request,
                         HttpServletResponse response,
                         HttpSession session,
                         RedirectAttributes redirect,
                         Model model) {
        String ip = request.getRemoteAddr();
        Optional<Duration> espera = limites.tentarAtivacao(ip);
        if (espera.isPresent()) {
            return PortalHomeController.muitasTentativas(espera.get(), VIEW, response, model);
        }
        Optional<Cliente> dono = ativacaoPortalService.clienteDoLink(token);
        if (dono.isEmpty()) {
            model.addAttribute("mensagemErro", AtivacaoPortalService.LINK_INVALIDO);
            return VIEW;
        }
        limites.ativacaoValida(ip);
        Cliente cliente;
        try {
            cliente = ativacaoPortalService.ativar(token, senha, confirmarSenha);
        } catch (BusinessException e) {
            model.addAttribute("mensagemErro", e.getMessage());
            if (AtivacaoPortalService.LINK_INVALIDO.equals(e.getMessage())) {
                // usado ou trocado por outro link entre a checagem acima e a ativação (ex.: clique duplo)
                return VIEW;
            }
            // Senha fora das regras: o link continua valendo, o formulário volta com o aviso
            prepararFormulario(model, token, dono.get());
            return VIEW;
        }
        // Mesmo cuidado do login: novo id de sessão, novo token CSRF e nada de outro cliente neste navegador
        trocaDeDonoDaSessao.trocar(request, response);
        session.removeAttribute(PortalHomeController.AGENDAMENTO_EM_ANDAMENTO);
        session.setAttribute("clienteLogado", cliente);
        redirect.addFlashAttribute("mensagemSucesso", "Senha criada! Bem-vindo(a), " + cliente.getNome() + ".");
        return "redirect:/portal";
    }

    private static void prepararFormulario(Model model, String token, Cliente cliente) {
        model.addAttribute("token", token);
        model.addAttribute("primeiroNome", cliente.getNome().trim().split("\\s+")[0]);
        model.addAttribute("email", cliente.getEmail());
    }
}
