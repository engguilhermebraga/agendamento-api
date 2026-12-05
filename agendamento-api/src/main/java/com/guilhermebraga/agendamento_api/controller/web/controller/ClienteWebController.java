package com.guilhermebraga.agendamento_api.controller.web.controller;

import com.guilhermebraga.agendamento_api.config.LinkDoPortal;
import com.guilhermebraga.agendamento_api.dto.request.ClienteRequest;
import com.guilhermebraga.agendamento_api.dto.response.ClienteResponse;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import com.guilhermebraga.agendamento_api.service.AgendamentoService;
import com.guilhermebraga.agendamento_api.service.AtivacaoPortalService;
import com.guilhermebraga.agendamento_api.service.ClienteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/web/clientes")
@RequiredArgsConstructor
@Slf4j
public class ClienteWebController {

    private final ClienteService clienteService;
    private final AgendamentoService agendamentoService;
    private final AtivacaoPortalService ativacaoPortalService;
    private final LinkDoPortal linkDoPortal;

    @GetMapping
    public String listar(Model model) {
        model.addAttribute("titulo", "Clientes");
        model.addAttribute("menuAtivo", "clientes");
        model.addAttribute("clientes", clienteService.listarTodos());
        return "clientes/listar";
    }

    @GetMapping("/novo")
    public String novo(Model model) {
        model.addAttribute("titulo", "Novo Cliente");
        model.addAttribute("menuAtivo", "clientes");
        model.addAttribute("cliente", new ClienteRequest());
        model.addAttribute("modoEdicao", false);
        return "clientes/formulario";
    }

    @PostMapping("/salvar")
    public String salvar(@Valid @ModelAttribute("cliente") ClienteRequest request,
                         BindingResult result,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            AuditoriaDoPainel.recusadaNaValidacao("cliente.criar", null);
            model.addAttribute("titulo", "Novo Cliente");
            model.addAttribute("menuAtivo", "clientes");
            model.addAttribute("modoEdicao", false);
            return "clientes/formulario";
        }
        try {
            Long novo = clienteService.criar(request).getId();
            AuditoriaDoPainel.sucesso("cliente.criar", novo);
            redirectAttributes.addFlashAttribute("mensagemSucesso", "Cliente cadastrado com sucesso!");
        } catch (BusinessException e) {
            AuditoriaDoPainel.falha("cliente.criar", null, e);
            redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
        } catch (DataIntegrityViolationException e) {
            AuditoriaDoPainel.falha("cliente.criar", null, e);
            AcaoDoPainel.registrarConflito(log, e);
            redirectAttributes.addFlashAttribute("mensagemErro", AcaoDoPainel.MENSAGEM_CONFLITO);
        } catch (Exception e) {
            AuditoriaDoPainel.falha("cliente.criar", null, e);
            log.error("Erro ao salvar cliente", e);
            redirectAttributes.addFlashAttribute("mensagemErro", "Erro inesperado ao salvar cliente.");
        }
        return "redirect:/web/clientes";
    }

    @GetMapping("/{id}")
    public String detalhe(@PathVariable Long id, Model model, RedirectAttributes redirectAttributes) {
        try {
            model.addAttribute("titulo", "Detalhes do Cliente");
            model.addAttribute("menuAtivo", "clientes");
            model.addAttribute("cliente", clienteService.buscarPorId(id));
            model.addAttribute("agendamentos", agendamentoService.listarPorCliente(id));
            model.addAttribute("acesso", ativacaoPortalService.acesso(id));
            return "clientes/detalhe";
        } catch (ResourceNotFoundException e) {
            redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
            return "redirect:/web/clientes";
        }
    }

    /**
     * Gera o link de acesso ao portal e volta ao detalhe, onde ele aparece uma única vez
     * (atributo flash: some ao recarregar a página).
     */
    @PostMapping("/{id}/link-ativacao")
    public String gerarLinkAtivacao(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        boolean linkGravado = false;
        try {
            AtivacaoPortalService.LinkGerado gerado = ativacaoPortalService.gerarLink(id);
            // Registrado assim que o link novo é gravado (o anterior já deixou de valer), antes de montar a
            // tela. Só o id do cliente: o link (o código) nunca vai para o log
            linkGravado = true;
            AuditoriaDoPainel.sucesso("cliente.gerar-link-ativacao", id);
            redirectAttributes.addFlashAttribute("linkAtivacao", linkDoPortal.ativacao(gerado.codigo()));
            redirectAttributes.addFlashAttribute("linkValidoAte", gerado.validoAte());
            redirectAttributes.addFlashAttribute("mensagemSucesso", gerado.redefinicao()
                    ? "Link para redefinir a senha gerado. Envie ao cliente; o link anterior, se havia, deixou de valer."
                    : "Link de ativação gerado. Envie ao cliente para ele criar a senha do portal.");
            return "redirect:/web/clientes/" + id;
        } catch (ResourceNotFoundException e) {
            AuditoriaDoPainel.falha("cliente.gerar-link-ativacao", id, e);
            redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
            return "redirect:/web/clientes";
        } catch (RuntimeException e) {
            // Erro inesperado ao gerar o link: segue para o tratamento de erros, como antes; aqui só fica
            // registrado (um erro depois de gravar o link já tem a linha de sucesso acima)
            if (!linkGravado) {
                AuditoriaDoPainel.falha("cliente.gerar-link-ativacao", id, e);
            }
            throw e;
        }
    }

    @GetMapping("/{id}/editar")
    public String editar(@PathVariable Long id, Model model, RedirectAttributes redirectAttributes) {
        try {
            ClienteResponse response = clienteService.buscarPorId(id);
            ClienteRequest request = ClienteRequest.builder()
                    .nome(response.getNome())
                    .email(response.getEmail())
                    .telefone(response.getTelefone())
                    .cpf(response.getCpf())
                    .build();
            model.addAttribute("titulo", "Editar Cliente");
            model.addAttribute("menuAtivo", "clientes");
            model.addAttribute("cliente", request);
            model.addAttribute("clienteId", id);
            model.addAttribute("modoEdicao", true);
            return "clientes/formulario";
        } catch (ResourceNotFoundException e) {
            redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
            return "redirect:/web/clientes";
        }
    }

    @PostMapping("/{id}/atualizar")
    public String atualizar(@PathVariable Long id,
                            @Valid @ModelAttribute("cliente") ClienteRequest request,
                            BindingResult result,
                            Model model,
                            RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            AuditoriaDoPainel.recusadaNaValidacao("cliente.atualizar", id);
            model.addAttribute("titulo", "Editar Cliente");
            model.addAttribute("menuAtivo", "clientes");
            model.addAttribute("clienteId", id);
            model.addAttribute("modoEdicao", true);
            return "clientes/formulario";
        }
        try {
            clienteService.atualizar(id, request);
            AuditoriaDoPainel.sucesso("cliente.atualizar", id);
            redirectAttributes.addFlashAttribute("mensagemSucesso", "Cliente atualizado com sucesso!");
        } catch (BusinessException | ResourceNotFoundException e) {
            AuditoriaDoPainel.falha("cliente.atualizar", id, e);
            redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
        } catch (DataIntegrityViolationException e) {
            AuditoriaDoPainel.falha("cliente.atualizar", id, e);
            AcaoDoPainel.registrarConflito(log, e);
            redirectAttributes.addFlashAttribute("mensagemErro", AcaoDoPainel.MENSAGEM_CONFLITO);
        } catch (Exception e) {
            AuditoriaDoPainel.falha("cliente.atualizar", id, e);
            log.error("Erro ao atualizar cliente id={}", id, e);
            redirectAttributes.addFlashAttribute("mensagemErro", "Erro inesperado ao atualizar cliente.");
        }
        return "redirect:/web/clientes";
    }

    @PostMapping("/{id}/deletar")
    public String deletar(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            clienteService.deletar(id);
            AuditoriaDoPainel.sucesso("cliente.apagar", id);
            redirectAttributes.addFlashAttribute("mensagemSucesso", "Cliente removido com sucesso!");
        } catch (BusinessException | ResourceNotFoundException e) {
            AuditoriaDoPainel.falha("cliente.apagar", id, e);
            redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
        } catch (Exception e) {
            AuditoriaDoPainel.falha("cliente.apagar", id, e);
            log.error("Erro ao deletar cliente id={}", id, e);
            redirectAttributes.addFlashAttribute("mensagemErro", "Erro inesperado ao remover cliente.");
        }
        return "redirect:/web/clientes";
    }
}
