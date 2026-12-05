package com.guilhermebraga.agendamento_api.controller.web.controller;

import com.guilhermebraga.agendamento_api.dto.request.ServicoRequest;
import com.guilhermebraga.agendamento_api.service.ServicoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@Slf4j
@RequestMapping("/web/servicos")
@RequiredArgsConstructor
public class ServicoWebController {

    private final ServicoService servicoService;

    @GetMapping
    public String listar(Model model) {
        model.addAttribute("titulo", "Servicos");
        model.addAttribute("servicos", servicoService.listarTodos());
        return "servicos/listar";
    }

    @GetMapping("/novo")
    public String formularioNovo(Model model) {
        model.addAttribute("titulo", "Novo Servico");
        model.addAttribute("servico", new ServicoRequest());
        return "servicos/formulario";
    }

    @PostMapping
    public String criar(@Valid @ModelAttribute ServicoRequest request, BindingResult validacao,
                        RedirectAttributes redirectAttributes) {
        AcaoDoPainel.executar(validacao, redirectAttributes, "Serviço cadastrado com sucesso!", log,
                "servico.criar", null, () -> servicoService.criar(request).getId());
        return "redirect:/web/servicos";
    }

    @GetMapping("/{id}/editar")
    public String formularioEditar(@PathVariable Long id, Model model) {
        var servico = servicoService.buscarPorId(id);
        var request = ServicoRequest.builder()
                .nome(servico.getNome())
                .descricao(servico.getDescricao())
                .duracaoMinutos(servico.getDuracaoMinutos())
                .preco(servico.getPreco())
                .build();
        model.addAttribute("titulo", "Editar Servico");
        model.addAttribute("servico", request);
        model.addAttribute("servicoId", id);
        return "servicos/formulario";
    }

    @PostMapping("/{id}")
    public String atualizar(@PathVariable Long id, @Valid @ModelAttribute ServicoRequest request,
                            BindingResult validacao, RedirectAttributes redirectAttributes) {
        AcaoDoPainel.executar(validacao, redirectAttributes, "Serviço atualizado com sucesso!", log,
                "servico.atualizar", id, () -> servicoService.atualizar(id, request).getId());
        return "redirect:/web/servicos";
    }

    @PostMapping("/{id}/deletar")
    public String deletar(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        AcaoDoPainel.executar(null, redirectAttributes, "Serviço removido com sucesso!", log,
                "servico.apagar", id, () -> {
                    servicoService.deletar(id);
                    return id;
                });
        return "redirect:/web/servicos";
    }
}
