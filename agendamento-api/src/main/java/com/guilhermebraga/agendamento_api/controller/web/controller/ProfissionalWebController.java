package com.guilhermebraga.agendamento_api.controller.web.controller;

import com.guilhermebraga.agendamento_api.dto.request.ProfissionalRequest;
import com.guilhermebraga.agendamento_api.service.ProfissionalService;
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
@RequestMapping("/web/profissionais")
@RequiredArgsConstructor
public class ProfissionalWebController {

    private final ProfissionalService profissionalService;

    @GetMapping
    public String listar(Model model) {
        model.addAttribute("titulo", "Profissionais");
        model.addAttribute("profissionais", profissionalService.listarTodos());
        return "profissionais/listar";
    }

    @GetMapping("/novo")
    public String formularioNovo(Model model) {
        model.addAttribute("titulo", "Novo Profissional");
        model.addAttribute("profissional", new ProfissionalRequest());
        return "profissionais/formulario";
    }

    @PostMapping
    public String criar(@Valid @ModelAttribute ProfissionalRequest request, BindingResult validacao,
                        RedirectAttributes redirectAttributes) {
        AcaoDoPainel.executar(validacao, redirectAttributes, "Profissional cadastrado com sucesso!", log,
                "profissional.criar", null, () -> profissionalService.criar(request).getId());
        return "redirect:/web/profissionais";
    }

    @GetMapping("/{id}/editar")
    public String formularioEditar(@PathVariable Long id, Model model) {
        var profissional = profissionalService.buscarPorId(id);
        var request = ProfissionalRequest.builder()
                .nome(profissional.getNome())
                .especialidade(profissional.getEspecialidade())
                .email(profissional.getEmail())
                .telefone(profissional.getTelefone())
                .horarioInicio(profissional.getHorarioInicio())
                .horarioFim(profissional.getHorarioFim())
                .build();
        model.addAttribute("titulo", "Editar Profissional");
        model.addAttribute("profissional", request);
        model.addAttribute("profissionalId", id);
        return "profissionais/formulario";
    }

    @PostMapping("/{id}")
    public String atualizar(@PathVariable Long id, @Valid @ModelAttribute ProfissionalRequest request,
                            BindingResult validacao, RedirectAttributes redirectAttributes) {
        AcaoDoPainel.executar(validacao, redirectAttributes, "Profissional atualizado com sucesso!", log,
                "profissional.atualizar", id, () -> profissionalService.atualizar(id, request).getId());
        return "redirect:/web/profissionais";
    }

    @PostMapping("/{id}/deletar")
    public String deletar(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        AcaoDoPainel.executar(null, redirectAttributes, "Profissional removido com sucesso!", log,
                "profissional.apagar", id, () -> {
                    profissionalService.deletar(id);
                    return id;
                });
        return "redirect:/web/profissionais";
    }
}
