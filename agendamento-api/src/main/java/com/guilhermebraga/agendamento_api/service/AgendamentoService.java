package com.guilhermebraga.agendamento_api.service;

import com.guilhermebraga.agendamento_api.config.HorarioFuncionamento;
import com.guilhermebraga.agendamento_api.dto.request.AgendamentoRequest;
import com.guilhermebraga.agendamento_api.dto.response.AgendamentoResponse;
import com.guilhermebraga.agendamento_api.entity.*;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import com.guilhermebraga.agendamento_api.mapper.AgendamentoMapper;
import com.guilhermebraga.agendamento_api.repository.AgendamentoRepository;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.repository.ProfissionalRepository;
import com.guilhermebraga.agendamento_api.repository.ServicoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Camada de serviço com as regras de negócio do Agendamento.
 * <p>
 * Regras implementadas:
 * 1. Cliente, Profissional e Serviço devem existir no sistema
 * 2. A data/hora deve ser futura e o atendimento deve começar e terminar dentro do horário
 *    de funcionamento ({@code agendamento.horario.inicio}/{@code fim}), valendo para API, painel e portal
 * 3. Não pode haver conflito de horário para o mesmo profissional
 * 4. Agendamentos CONCLUIDOS não podem ser alterados
 * 5. O status só pode seguir o fluxo permitido
 *
 * @author Guilherme Braga
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AgendamentoService {

    private final AgendamentoRepository agendamentoRepository;
    private final ClienteRepository clienteRepository;
    private final ProfissionalRepository profissionalRepository;
    private final ServicoRepository servicoRepository;
    private final AgendamentoMapper agendamentoMapper;
    /** Expediente, dias da semana e feriados ({@code agendamento.horario.*}). */
    private final HorarioFuncionamento horarioFuncionamento;

    @Value("${agendamento.cancelamento.antecedencia-horas:2}")
    private int antecedenciaCancelamentoHoras;


    // Status ativos — únicos que bloqueiam horário e geram conflito
    private static final List<StatusAgendamento> STATUS_ATIVOS =
            List.of(StatusAgendamento.AGENDADO, StatusAgendamento.CONFIRMADO);

    // ----------------------------------------------------------------
    // CRIAR AGENDAMENTO
    // ----------------------------------------------------------------

    /**
     * Cria um novo agendamento após validar todas as regras de negócio.
     */
    @Transactional
    public AgendamentoResponse criar(AgendamentoRequest request) {
        log.info("Criando agendamento para cliente: {}", request.getClienteId());

        // Busca as entidades relacionadas — lança 404 se não existirem
        Cliente cliente = clienteRepository.findById(request.getClienteId())
                .orElseThrow(() -> new ResourceNotFoundException("Cliente", request.getClienteId()));

        Profissional profissional = profissionalRepository.findByIdComBloqueio(request.getProfissionalId())
                .orElseThrow(() -> new ResourceNotFoundException("Profissional", request.getProfissionalId()));

        Servico servico = servicoRepository.findById(request.getServicoId())
                .orElseThrow(() -> new ResourceNotFoundException("Serviço", request.getServicoId()));

        // Calcula o horário de término com base na duração do serviço
        LocalDateTime dataHora = Objects.requireNonNull(request.getDataHora(), "dataHora é obrigatória");
        LocalDateTime dataHoraFim = dataHora.plusMinutes(servico.getDuracaoMinutos());
        validarNaoPassado(dataHora);
        validarExpediente(profissional, dataHora, dataHoraFim);

        // Verifica conflito de horário para o profissional
        List<Agendamento> conflitos = agendamentoRepository.findConflitosHorario(
                profissional.getId(),
                dataHora,
                dataHoraFim,
                STATUS_ATIVOS
        );

        if (!conflitos.isEmpty()) {
            log.warn("Conflito ao criar agendamento: profissional {} já tem horário ocupado em {}",
                    profissional.getId(), dataHora);
            throw new BusinessException(
                    "O profissional já possui um agendamento neste horário. " +
                            "Por favor, escolha outro horário ou profissional.");
        }

        // Monta e persiste o agendamento
        Agendamento agendamento = agendamentoMapper.toEntity(request, cliente, profissional, servico);
        Agendamento salvo = agendamentoRepository.save(agendamento);
        log.info("Agendamento criado com sucesso: id={}, cliente={}, profissional={}, dataHora={}",
                salvo.getId(), cliente.getId(), profissional.getId(), salvo.getDataHora());
        return agendamentoMapper.toResponse(salvo);
    }

    // ----------------------------------------------------------------
    // LISTAR TODOS
    // ----------------------------------------------------------------

    /**
     * Retorna a lista completa de agendamentos.
     */
    @Transactional(readOnly = true)
    public List<AgendamentoResponse> listarTodos() {
        return agendamentoRepository.findAll()
                .stream()
                .map(agendamentoMapper::toResponse)
                .toList();
    }

    // ----------------------------------------------------------------
    // BUSCAR POR ID
    // ----------------------------------------------------------------

    /**
     * Busca um agendamento pelo ID ou lança 404.
     */
    @Transactional(readOnly = true)
    public AgendamentoResponse buscarPorId(Long id) {
        return agendamentoMapper.toResponse(buscarOuLancarExcecao(id));
    }

    // ----------------------------------------------------------------
    // ATUALIZAR
    // ----------------------------------------------------------------

    /**
     * Atualiza os dados de um agendamento existente.
     * Agendamentos CONCLUIDOS não podem ser alterados.
     */
    @Transactional
    public AgendamentoResponse atualizar(Long id, AgendamentoRequest request) {
        log.info("Atualizando agendamento: id={}", id);
        try {
            Agendamento agendamento = buscarOuLancarExcecao(id);

            // Agendamentos concluídos são imutáveis
            if (agendamento.getStatus() == StatusAgendamento.CONCLUIDO) {
                throw new BusinessException(
                        "Agendamentos concluídos não podem ser alterados.");
            }

            // Agendamentos cancelados não podem ser reativados
            if (agendamento.getStatus() == StatusAgendamento.CANCELADO) {
                throw new BusinessException(
                        "Agendamentos cancelados não podem ser alterados.");
            }

            // Mudança de status pela edição segue o mesmo fluxo do PATCH /status
            if (request.getStatus() != null && request.getStatus() != agendamento.getStatus()) {
                validarTransicaoStatus(agendamento.getStatus(), request.getStatus());
            }

            // Busca as entidades relacionadas
            Cliente cliente = clienteRepository.findById(request.getClienteId())
                    .orElseThrow(() -> new ResourceNotFoundException("Cliente", request.getClienteId()));

            Profissional profissional = profissionalRepository.findByIdComBloqueio(request.getProfissionalId())
                    .orElseThrow(() -> new ResourceNotFoundException("Profissional", request.getProfissionalId()));

            Servico servico = servicoRepository.findById(request.getServicoId())
                    .orElseThrow(() -> new ResourceNotFoundException("Serviço", request.getServicoId()));

            // Calcula o novo horário de término
            LocalDateTime dataHora = Objects.requireNonNull(request.getDataHora(), "dataHora é obrigatória");
            LocalDateTime dataHoraFim = dataHora.plusMinutes(servico.getDuracaoMinutos());
            // Regras de horário só quando o horário muda (data, serviço ou profissional): editar outros
            // dados de um agendamento antigo, ou que ficou fora de um expediente alterado depois, continua possível
            boolean mudouData = !dataHora.equals(agendamento.getDataHora());
            boolean mudouHorario = mudouData
                    || !profissional.getId().equals(agendamento.getProfissional().getId())
                    || !servico.getId().equals(agendamento.getServico().getId());
            if (mudouData) {
                validarNaoPassado(dataHora);
            }
            if (mudouHorario) {
                validarExpediente(profissional, dataHora, dataHoraFim);
            }

            // Verifica conflito ignorando o próprio agendamento
            List<Agendamento> conflitos = agendamentoRepository.findConflitosHorarioExcluindoId(
                    profissional.getId(),
                    dataHora,
                    dataHoraFim,
                    STATUS_ATIVOS,
                    id
            );

            if (!conflitos.isEmpty()) {
                log.warn("Conflito ao atualizar agendamento id={}: profissional {} já tem horário ocupado em {}",
                        id, profissional.getId(), dataHora);
                throw new BusinessException(
                        "O profissional já possui um agendamento neste horário. " +
                                "Por favor, escolha outro horário ou profissional.");
            }

            agendamentoMapper.updateEntityFromRequest(request, agendamento, cliente, profissional, servico);
            Agendamento atualizado = agendamentoRepository.save(agendamento);
            log.info("Agendamento atualizado: id={}", atualizado.getId());
            return agendamentoMapper.toResponse(atualizado);
        } catch (BusinessException | ResourceNotFoundException e) {
            // Erros de regra de negócio — apenas propagamos (já logados em WARN)
            throw e;
        } catch (Exception e) {
            log.error("Erro ao atualizar agendamento", e);
            throw e;
        }
    }

    // ----------------------------------------------------------------
    // ATUALIZAR STATUS
    // ----------------------------------------------------------------

    /**
     * Atualiza apenas o status de um agendamento.
     * Valida o fluxo permitido de transições de status.
     */
    @Transactional
    public AgendamentoResponse atualizarStatus(Long id, StatusAgendamento novoStatus) {
        log.info("Atualizando status do agendamento id={} para {}", id, novoStatus);

        Agendamento agendamento = buscarOuLancarExcecao(id);
        StatusAgendamento statusAtual = agendamento.getStatus();

        // Valida as transições de status permitidas
        validarTransicaoStatus(statusAtual, novoStatus);

        agendamento.setStatus(novoStatus);
        Agendamento salvo = agendamentoRepository.save(agendamento);
        log.info("Status do agendamento id={} alterado: {} → {}", id, statusAtual, novoStatus);
        return agendamentoMapper.toResponse(salvo);
    }

    // ----------------------------------------------------------------
    // CANCELAR
    // ----------------------------------------------------------------

    /**
     * Cancela um agendamento — equivale a setar status CANCELADO.
     * Agendamentos já concluídos não podem ser cancelados.
     */
    @Transactional
    public void cancelar(Long id) {
        log.info("Cancelando agendamento: id={}", id);

        Agendamento agendamento = buscarOuLancarExcecao(id);

        if (agendamento.getStatus() == StatusAgendamento.CONCLUIDO) {
            throw new BusinessException(
                    "Agendamentos concluídos não podem ser cancelados.");
        }

        if (agendamento.getStatus() == StatusAgendamento.CANCELADO) {
            throw new BusinessException(
                    "Este agendamento já está cancelado.");
        }

        agendamento.setStatus(StatusAgendamento.CANCELADO);
        agendamentoRepository.save(agendamento);
        log.info("Agendamento cancelado: id={}", id);
    }

    // ----------------------------------------------------------------
    // EXCLUSÃO FÍSICA
    // ----------------------------------------------------------------

    /**
     * Remove permanentemente um agendamento do banco de dados.
     * Diferente de cancelar(), esta operação é irreversível.
     */
    @Transactional
    public void deletar(Long id) {
        log.info("Deletando agendamento permanentemente: id={}", id);
        Agendamento agendamento = buscarOuLancarExcecao(id);
        agendamentoRepository.delete(agendamento);
        log.info("Agendamento id={} removido com sucesso", id);
    }

    // ----------------------------------------------------------------
    // PORTAL — HORÁRIOS DISPONÍVEIS
    // ----------------------------------------------------------------

    /**
     * Calcula os horários disponíveis de um profissional para um serviço em uma data.
     * Gera slots a partir do horário de atendimento, remove os já ocupados.
     */
    @Transactional(readOnly = true)
    public List<LocalTime> buscarHorariosDisponiveis(Long profissionalId, Long servicoId, LocalDate data) {

        Profissional profissional = profissionalRepository.findById(profissionalId)
                .orElseThrow(() -> new ResourceNotFoundException("Profissional", profissionalId));

        Servico servico = servicoRepository.findById(servicoId)
                .orElseThrow(() -> new ResourceNotFoundException("Serviço", servicoId));

        // Dia fechado (dia da semana fora da lista ou feriado) ou que já passou: nenhum horário
        if (!horarioFuncionamento.abertoEm(data) || data.isBefore(LocalDate.now())) {
            return List.of();
        }

        // Expediente do profissional, quando ele tem um; senão, o geral
        LocalTime inicio = inicioExpediente(profissional);
        LocalTime fim = fimExpediente(profissional);
        int duracaoMinutos = servico.getDuracaoMinutos();

        // Busca agendamentos ativos do profissional nesse dia
        LocalDateTime inicioDia = data.atStartOfDay();
        LocalDateTime fimDia = data.plusDays(1).atStartOfDay();
        List<Agendamento> agendamentosDoDia = agendamentoRepository
                .findConflitosHorario(profissionalId, inicioDia, fimDia, STATUS_ATIVOS);

        // Gera os slots de 30 em 30 minutos e remove os ocupados. A conta é feita com LocalDateTime:
        // com LocalTime, um expediente até 23:30 ou mais voltaria para 00:00 e o laço nunca terminaria.
        List<LocalTime> slots = new ArrayList<>();
        LocalDateTime fimExpediente = data.atTime(fim);
        LocalDateTime agora = LocalDateTime.now();

        for (LocalDateTime slotInicio = data.atTime(inicio);
             !slotInicio.plusMinutes(duracaoMinutos).isAfter(fimExpediente);
             slotInicio = slotInicio.plusMinutes(30)) {
            LocalDateTime slotFim = slotInicio.plusMinutes(duracaoMinutos);
            LocalDateTime inicioSlot = slotInicio;

            boolean ocupado = agendamentosDoDia.stream().anyMatch(a ->
                    a.getDataHora().isBefore(slotFim) && inicioSlot.isBefore(a.getDataHoraFim()));

            // Hoje: ignora os horários que já passaram
            if (!ocupado && !slotInicio.isBefore(agora)) {
                slots.add(slotInicio.toLocalTime());
            }
        }

        return slots;
    }

    // ----------------------------------------------------------------
    // PORTAL — LISTAR POR CLIENTE
    // ----------------------------------------------------------------

    /**
     * Retorna os agendamentos de um cliente, ordenados por data desc.
     */
    @Transactional(readOnly = true)
    public List<AgendamentoResponse> listarPorCliente(Long clienteId) {
        return agendamentoRepository.findByClienteIdOrderByDataHoraDesc(clienteId)
                .stream()
                .map(agendamentoMapper::toResponse)
                .toList();
    }

    // ----------------------------------------------------------------
    // PORTAL — CANCELAMENTO PELO CLIENTE
    // ----------------------------------------------------------------

    /**
     * Cancela um agendamento validando posse do cliente e antecedência mínima.
     */
    @Transactional
    public void cancelarPeloCliente(Long agendamentoId, Long clienteId) {
        log.info("Cancelamento solicitado pelo cliente: agendamentoId={}, clienteId={}", agendamentoId, clienteId);

        Agendamento agendamento = buscarOuLancarExcecao(agendamentoId);

        if (!agendamento.getCliente().getId().equals(clienteId)) {
            log.warn("Tentativa de cancelar agendamento de outro cliente: agendamentoId={}, clienteId={}",
                    agendamentoId, clienteId);
            throw new BusinessException("Este agendamento não pertence ao cliente informado.");
        }

        if (agendamento.getStatus() == StatusAgendamento.CONCLUIDO) {
            throw new BusinessException("Agendamentos concluídos não podem ser cancelados.");
        }

        if (agendamento.getStatus() == StatusAgendamento.CANCELADO) {
            throw new BusinessException("Este agendamento já está cancelado.");
        }

        // Valida antecedência mínima
        LocalDateTime limiteMin = agendamento.getDataHora().minusHours(antecedenciaCancelamentoHoras);
        if (LocalDateTime.now().isAfter(limiteMin)) {
            throw new BusinessException(
                    "O cancelamento deve ser feito com pelo menos " + antecedenciaCancelamentoHoras +
                            " hora(s) de antecedência.");
        }

        agendamento.setStatus(StatusAgendamento.CANCELADO);
        agendamentoRepository.save(agendamento);
    }

    // ----------------------------------------------------------------
    // PORTAL — CRIAR AGENDAMENTO PELO PORTAL
    // ----------------------------------------------------------------

    /**
     * Cria um agendamento a partir dos dados do portal (IDs + dataHora).
     */
    @Transactional
    public AgendamentoResponse criarPeloPortal(Long clienteId, Long profissionalId, Long servicoId, LocalDateTime dataHora) {
        log.info("Criando agendamento via portal para cliente: {}", clienteId);

        Cliente cliente = clienteRepository.findById(clienteId)
                .orElseThrow(() -> new ResourceNotFoundException("Cliente", clienteId));

        Profissional profissional = profissionalRepository.findByIdComBloqueio(profissionalId)
                .orElseThrow(() -> new ResourceNotFoundException("Profissional", profissionalId));

        Servico servico = servicoRepository.findById(servicoId)
                .orElseThrow(() -> new ResourceNotFoundException("Serviço", servicoId));

        LocalDateTime dataHoraFim = dataHora.plusMinutes(servico.getDuracaoMinutos());
        validarNaoPassado(dataHora);
        validarExpediente(profissional, dataHora, dataHoraFim);

        List<Agendamento> conflitos = agendamentoRepository.findConflitosHorario(
                profissional.getId(), dataHora, dataHoraFim, STATUS_ATIVOS);

        if (!conflitos.isEmpty()) {
            log.warn("Conflito ao criar agendamento via portal: profissional {} já tem horário ocupado em {}",
                    profissional.getId(), dataHora);
            throw new BusinessException(
                    "O profissional já possui um agendamento neste horário. " +
                            "Por favor, escolha outro horário ou profissional.");
        }

        Agendamento agendamento = Agendamento.builder()
                .cliente(cliente)
                .profissional(profissional)
                .servico(servico)
                .dataHora(dataHora)
                .dataHoraFim(dataHoraFim)
                .status(StatusAgendamento.AGENDADO)
                .build();

        return agendamentoMapper.toResponse(agendamentoRepository.save(agendamento));
    }

    // ----------------------------------------------------------------
    // MÉTODOS AUXILIARES
    // ----------------------------------------------------------------

    /** Recusa data/hora no passado (a API já barra com @Future; painel e portal passam por aqui). */
    private void validarNaoPassado(LocalDateTime dataHora) {
        if (dataHora.isBefore(LocalDateTime.now())) {
            throw new BusinessException("Não é possível agendar para uma data ou horário no passado.");
        }
    }

    /**
     * A clínica precisa abrir no dia (dia da semana e feriados) e o atendimento inteiro
     * (início + duração do serviço) precisa caber no expediente do mesmo dia.
     */
    private void validarExpediente(Profissional profissional, LocalDateTime inicio, LocalDateTime fim) {
        horarioFuncionamento.motivoFechado(inicio.toLocalDate()).ifPresent(motivo -> {
            throw new BusinessException("A clínica não abre neste dia (" + motivo + "). Escolha outra data.");
        });
        LocalTime inicioExpediente = inicioExpediente(profissional);
        LocalTime fimExpediente = fimExpediente(profissional);
        if (!HorarioFuncionamento.cabeNoExpediente(inicio, fim, inicioExpediente, fimExpediente)) {
            String de = profissional.getHorarioInicio() != null ? "atendimento do profissional" : "funcionamento";
            throw new BusinessException("O agendamento precisa começar e terminar dentro do horário de " + de
                    + " (" + HorarioFuncionamento.descricao(inicioExpediente, fimExpediente) + ").");
        }
    }

    /** Expediente próprio do profissional (os dois horários vêm juntos) ou o geral da clínica. */
    private LocalTime inicioExpediente(Profissional profissional) {
        return profissional.getHorarioInicio() != null ? profissional.getHorarioInicio() : horarioFuncionamento.getInicio();
    }

    private LocalTime fimExpediente(Profissional profissional) {
        return profissional.getHorarioFim() != null ? profissional.getHorarioFim() : horarioFuncionamento.getFim();
    }

    /**
     * Busca o agendamento ou lança ResourceNotFoundException.
     */
    private Agendamento buscarOuLancarExcecao(Long id) {
        return agendamentoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Agendamento", id));
    }

    /**
     * Valida se a transição de status é permitida conforme o fluxo:
     * <p>
     * AGENDADO   → CONFIRMADO, CANCELADO
     * CONFIRMADO → CONCLUIDO, CANCELADO
     * CONCLUIDO  → (nenhuma transição permitida)
     * CANCELADO  → (nenhuma transição permitida)
     */
    private void validarTransicaoStatus(StatusAgendamento atual, StatusAgendamento novo) {

        boolean transicaoValida = switch (atual) {
            case AGENDADO -> novo == StatusAgendamento.CONFIRMADO
                    || novo == StatusAgendamento.CANCELADO;
            case CONFIRMADO -> novo == StatusAgendamento.CONCLUIDO
                    || novo == StatusAgendamento.CANCELADO;
            case CONCLUIDO, CANCELADO -> false;
        };

        if (!transicaoValida) {
            throw new BusinessException(
                    "Transição de status inválida: " + atual + " → " + novo + ". " +
                            "Verifique o fluxo permitido de status.");
        }
    }
}