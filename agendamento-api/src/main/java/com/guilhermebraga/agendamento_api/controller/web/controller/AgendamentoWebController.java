package com.guilhermebraga.agendamento_api.controller.web.controller;

import com.guilhermebraga.agendamento_api.dto.request.AgendamentoRequest;
import com.guilhermebraga.agendamento_api.dto.response.AgendamentoResponse;
import com.guilhermebraga.agendamento_api.entity.StatusAgendamento;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import com.guilhermebraga.agendamento_api.service.AgendamentoService;
import com.guilhermebraga.agendamento_api.service.ClienteService;
import com.guilhermebraga.agendamento_api.service.ProfissionalService;
import com.guilhermebraga.agendamento_api.service.ServicoService;
import jakarta.validation.Valid;
import jakarta.validation.groups.Default;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/web/agendamentos")
@RequiredArgsConstructor
@Slf4j
public class AgendamentoWebController {

    /** Nome do campo na tela, para a mensagem de valor que não se converte (ex.: data malformada). */
    private static final Map<String, String> CAMPOS = Map.of(
            "clienteId", "cliente", "profissionalId", "profissional", "servicoId", "serviço",
            "dataHora", "data e hora", "status", "status");

    private final AgendamentoService agendamentoService;
    private final ClienteService clienteService;
    private final ProfissionalService profissionalService;
    private final ServicoService servicoService;

    @GetMapping
    public String raiz() {
        return "redirect:/web/agendamentos/listar";
    }

    @GetMapping("/listar")
    public String listar(
            @RequestParam(required = false) StatusAgendamento status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim,
            Model model) {

        List<AgendamentoResponse> agendamentos = agendamentoService.listarTodos();

        if (status != null) {
            agendamentos = agendamentos.stream()
                    .filter(a -> a.getStatus() == status)
                    .toList();
        }
        if (dataInicio != null) {
            LocalDateTime inicio = dataInicio.atStartOfDay();
            agendamentos = agendamentos.stream()
                    .filter(a -> !a.getDataHora().isBefore(inicio))
                    .toList();
        }
        if (dataFim != null) {
            LocalDateTime fim = dataFim.atTime(23, 59, 59);
            agendamentos = agendamentos.stream()
                    .filter(a -> !a.getDataHora().isAfter(fim))
                    .toList();
        }

        model.addAttribute("titulo", "Agendamentos");
        model.addAttribute("menuAtivo", "agendamentos");
        model.addAttribute("agendamentos", agendamentos);
        model.addAttribute("statusList", StatusAgendamento.values());
        model.addAttribute("statusSelecionado", status);
        model.addAttribute("dataInicio", dataInicio);
        model.addAttribute("dataFim", dataFim);
        return "agendamentos/listar";
    }

    @GetMapping("/novo")
    public String formularioNovo(Model model) {
        model.addAttribute("titulo", "Novo Agendamento");
        model.addAttribute("menuAtivo", "agendamentos");
        model.addAttribute("agendamento", new AgendamentoRequest());
        popularSelects(model);
        return "agendamentos/formulario";
    }

    @PostMapping("/salvar")
    public String salvar(@Validated({Default.class, AgendamentoRequest.NaCriacao.class})
                         @ModelAttribute("agendamento") AgendamentoRequest request, BindingResult validacao,
                         Model model, RedirectAttributes redirectAttributes) {
        // Mesmas regras da API (obrigatórios e data futura): o formulário volta preenchido, sem chamar o service
        if (validacao.hasErrors()) {
            AuditoriaDoPainel.recusadaNaValidacao("agendamento.criar", null);
            return voltarAoFormularioNovo(model, mensagemDeValidacao(validacao));
        }
        try {
            Long novo = agendamentoService.criar(request).getId();
            AuditoriaDoPainel.sucesso("agendamento.criar", novo);
            redirectAttributes.addFlashAttribute("mensagemSucesso", "Agendamento criado com sucesso!");
            return "redirect:/web/agendamentos/listar";
        } catch (BusinessException e) {
            AuditoriaDoPainel.falha("agendamento.criar", null, e);
            log.warn("Conflito ao criar agendamento: {}", e.getMessage());
            return voltarAoFormularioNovo(model, e.getMessage());
        } catch (Exception e) {
            // O tipo da exceção separa recusa (ex.: cliente inexistente) de erro inesperado, sem mudar a tela
            AuditoriaDoPainel.falha("agendamento.criar", null, e);
            log.error("Erro inesperado ao criar agendamento", e);
            redirectAttributes.addFlashAttribute("mensagemErro", "Erro inesperado. Tente novamente.");
            return "redirect:/web/agendamentos/listar";
        }
    }

    @GetMapping("/editar/{id}")
    public String formularioEditar(@PathVariable Long id, Model model,
                                   RedirectAttributes redirectAttributes) {
        try {
            AgendamentoResponse agendamento = agendamentoService.buscarPorId(id);
            StatusAgendamento statusAtual = agendamento.getStatus();
            boolean bloqueado = statusAtual == StatusAgendamento.CONCLUIDO
                    || statusAtual == StatusAgendamento.CANCELADO;

            AgendamentoRequest request = AgendamentoRequest.builder()
                    .clienteId(agendamento.getClienteId())
                    .profissionalId(agendamento.getProfissionalId())
                    .servicoId(agendamento.getServicoId())
                    .dataHora(agendamento.getDataHora())
                    .status(agendamento.getStatus())
                    .build();

            model.addAttribute("titulo", "Editar Agendamento");
            model.addAttribute("menuAtivo", "agendamentos");
            model.addAttribute("agendamento", request);
            model.addAttribute("agendamentoId", id);
            model.addAttribute("statusAtual", statusAtual);
            model.addAttribute("bloqueado", bloqueado);
            model.addAttribute("statusList", StatusAgendamento.values());
            popularSelects(model);
            return "agendamentos/editar";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("mensagemErro", "Agendamento não encontrado.");
            return "redirect:/web/agendamentos/listar";
        }
    }

    @PostMapping("/atualizar/{id}")
    public String atualizar(@PathVariable Long id,
                            @Valid @ModelAttribute("agendamento") AgendamentoRequest request,
                            BindingResult validacao, Model model, RedirectAttributes redirectAttributes) {
        // Só os obrigatórios: a data no passado o service confere apenas se ela mudar
        if (validacao.hasErrors()) {
            // Agendamento que não existe: volta à lista, como ao abrir a edição, em vez de uma tela sem registro
            try {
                agendamentoService.buscarPorId(id);
            } catch (ResourceNotFoundException e) {
                AuditoriaDoPainel.falha("agendamento.atualizar", id, e);
                redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
                return "redirect:/web/agendamentos/listar";
            } catch (RuntimeException e) {
                AuditoriaDoPainel.falha("agendamento.atualizar", id, e);
                log.error("Erro inesperado ao conferir o agendamento id={} na edição", id, e);
                redirectAttributes.addFlashAttribute("mensagemErro", "Erro inesperado. Tente novamente.");
                return "redirect:/web/agendamentos/listar";
            }
            AuditoriaDoPainel.recusadaNaValidacao("agendamento.atualizar", id);
            return voltarAoFormularioDeEdicao(id, request, model, mensagemDeValidacao(validacao));
        }
        try {
            agendamentoService.atualizar(id, request);
            AuditoriaDoPainel.sucesso("agendamento.atualizar", id);
            redirectAttributes.addFlashAttribute("mensagemSucesso", "Agendamento atualizado com sucesso!");
            return "redirect:/web/agendamentos/listar";
        } catch (BusinessException e) {
            AuditoriaDoPainel.falha("agendamento.atualizar", id, e);
            log.warn("Conflito ao atualizar agendamento id={}: {}", id, e.getMessage());
            return voltarAoFormularioDeEdicao(id, request, model, e.getMessage());
        } catch (Exception e) {
            AuditoriaDoPainel.falha("agendamento.atualizar", id, e);
            log.error("Erro inesperado ao atualizar agendamento id={}", id, e);
            redirectAttributes.addFlashAttribute("mensagemErro", "Erro inesperado. Tente novamente.");
            return "redirect:/web/agendamentos/listar";
        }
    }

    @GetMapping("/{id}/status")
    public String formularioStatus(@PathVariable Long id, Model model,
                                   RedirectAttributes redirectAttributes) {
        try {
            AgendamentoResponse agendamento = agendamentoService.buscarPorId(id);
            StatusAgendamento statusAtual = agendamento.getStatus();
            List<StatusAgendamento> transicoes = switch (statusAtual) {
                case AGENDADO   -> List.of(StatusAgendamento.CONFIRMADO, StatusAgendamento.CANCELADO);
                case CONFIRMADO -> List.of(StatusAgendamento.CONCLUIDO,  StatusAgendamento.CANCELADO);
                default         -> List.of();
            };
            model.addAttribute("titulo", "Alterar Status");
            model.addAttribute("menuAtivo", "agendamentos");
            model.addAttribute("agendamento", agendamento);
            model.addAttribute("transicoes", transicoes);
            return "agendamentos/alterar-status";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("mensagemErro", "Agendamento não encontrado.");
            return "redirect:/web/agendamentos/listar";
        }
    }

    @PostMapping("/status/{id}")
    public String mudarStatus(@PathVariable Long id,
                              @RequestParam StatusAgendamento novoStatus,
                              RedirectAttributes redirectAttributes) {
        try {
            agendamentoService.atualizarStatus(id, novoStatus);
            AuditoriaDoPainel.sucesso("agendamento.mudar-status", id);
            redirectAttributes.addFlashAttribute("mensagemSucesso", "Status alterado para " + novoStatus + " com sucesso!");
        } catch (Exception e) {
            // A tela continua com a mensagem da exceção (mensagem genérica para erro inesperado: backlog)
            AuditoriaDoPainel.falha("agendamento.mudar-status", id, e);
            redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
        }
        return "redirect:/web/agendamentos/listar";
    }

    @PostMapping("/cancelar/{id}")
    public String cancelar(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            agendamentoService.cancelar(id);
            AuditoriaDoPainel.sucesso("agendamento.cancelar", id);
            redirectAttributes.addFlashAttribute("mensagemSucesso", "Agendamento cancelado com sucesso!");
        } catch (Exception e) {
            AuditoriaDoPainel.falha("agendamento.cancelar", id, e);
            redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
        }
        return "redirect:/web/agendamentos/listar";
    }

    @PostMapping("/deletar/{id}")
    public String deletar(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            agendamentoService.deletar(id);
            AuditoriaDoPainel.sucesso("agendamento.apagar", id);
            redirectAttributes.addFlashAttribute("mensagemSucesso", "Agendamento removido com sucesso!");
        } catch (Exception e) {
            AuditoriaDoPainel.falha("agendamento.apagar", id, e);
            redirectAttributes.addFlashAttribute("mensagemErro", e.getMessage());
        }
        return "redirect:/web/agendamentos/listar";
    }

    private String voltarAoFormularioNovo(Model model, String mensagemErro) {
        model.addAttribute("mensagemErro", mensagemErro);
        model.addAttribute("titulo", "Novo Agendamento");
        model.addAttribute("menuAtivo", "agendamentos");
        popularSelects(model);
        return "agendamentos/formulario";
    }

    /** Volta à edição com o que foi enviado; o status atual e o bloqueio vêm do banco, como ao abrir a tela. */
    private String voltarAoFormularioDeEdicao(Long id, AgendamentoRequest request, Model model, String mensagemErro) {
        StatusAgendamento statusAtual = statusGravado(id);
        model.addAttribute("mensagemErro", mensagemErro);
        model.addAttribute("titulo", "Editar Agendamento");
        model.addAttribute("menuAtivo", "agendamentos");
        model.addAttribute("agendamentoId", id);
        model.addAttribute("statusAtual", statusAtual);
        model.addAttribute("bloqueado", statusAtual == StatusAgendamento.CONCLUIDO
                || statusAtual == StatusAgendamento.CANCELADO);
        model.addAttribute("statusList", StatusAgendamento.values());
        popularSelects(model);
        return "agendamentos/editar";
    }

    /**
     * Status gravado do agendamento, só para o selo e o bloqueio da tela. Se a leitura falhar (registro
     * apagado no meio do caminho, banco fora), devolve null: a tela volta com a mensagem, sem o selo, em vez
     * de virar página de erro depois de a recusa já estar registrada.
     */
    private StatusAgendamento statusGravado(Long id) {
        try {
            return agendamentoService.buscarPorId(id).getStatus();
        } catch (RuntimeException e) {
            log.warn("Não foi possível ler o status do agendamento id={} para a tela de edição", id, e);
            return null;
        }
    }

    /**
     * Mensagens dos campos recusados. Valor que não se converte (ex.: data malformada) vira "Valor inválido
     * em ...", sem o texto técnico do Spring (que traz nomes de classes), e não repete o "obrigatório" do
     * mesmo campo.
     */
    static String mensagemDeValidacao(BindingResult validacao) {
        Set<String> naoConvertidos = validacao.getFieldErrors().stream()
                .filter(FieldError::isBindingFailure).map(FieldError::getField).collect(Collectors.toSet());
        return validacao.getAllErrors().stream()
                .map(erro -> {
                    if (erro instanceof FieldError campo && naoConvertidos.contains(campo.getField())) {
                        return "Valor inválido em " + CAMPOS.getOrDefault(campo.getField(), campo.getField()) + ".";
                    }
                    return erro.getDefaultMessage();
                })
                .filter(java.util.Objects::nonNull).distinct().sorted()
                .collect(Collectors.joining(" "));
    }

    private void popularSelects(Model model) {
        model.addAttribute("clientes", clienteService.listarTodos());
        model.addAttribute("profissionais", profissionalService.listarTodos());
        model.addAttribute("servicos", servicoService.listarTodos());
    }
}
