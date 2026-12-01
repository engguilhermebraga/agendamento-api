package com.guilhermebraga.agendamento_api.service;

import com.guilhermebraga.agendamento_api.dto.request.ClienteRequest;
import com.guilhermebraga.agendamento_api.dto.response.ClienteResponse;
import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import com.guilhermebraga.agendamento_api.mapper.ClienteMapper;
import com.guilhermebraga.agendamento_api.repository.AgendamentoRepository;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Camada de serviço com as regras de negócio do Cliente.
 * Valida duplicidade de CPF e e-mail antes de persistir.
 *
 * @author Guilherme Braga
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ClienteService {

    private final ClienteRepository clienteRepository;
    private final AgendamentoRepository agendamentoRepository;
    private final ClienteMapper clienteMapper;
    private final PasswordEncoder passwordEncoder;

    /**
     * Resposta única do cadastro público do portal quando o e-mail ou o CPF já existe. Não repete o
     * dado digitado nem diz qual dos dois conflitou: o cadastro não serve para descobrir quem é
     * cliente. Quem a clínica cadastrou ativa a conta pelo link, não se cadastra de novo.
     */
    public static final String CADASTRO_RECUSADO_NO_PORTAL =
            "Não foi possível concluir o cadastro com esses dados. Se você já tem conta, faça login. "
                    + "Se foi cadastrado pela clínica, peça a ela o link de ativação.";

    /**
     * Cadastra novo cliente após validar duplicidade de CPF e e-mail.
     */
    @Transactional
    public ClienteResponse criar(ClienteRequest request) {
        log.info("Criando cliente: {}", request.getEmail());

        // Verifica duplicidade de e-mail
        if (clienteRepository.findByEmail(request.getEmail()).isPresent()) {
            log.warn("Tentativa de cadastro duplicado de cliente — e-mail já existe: {}", request.getEmail());
            throw new BusinessException(
                    "Já existe um cliente cadastrado com o e-mail: " + request.getEmail());
        }

        // Verifica duplicidade de CPF
        if (clienteRepository.findByCpf(request.getCpf()).isPresent()) {
            log.warn("Tentativa de cadastro duplicado de cliente — CPF já existe: {}", request.getCpf());
            throw new BusinessException(
                    "Já existe um cliente cadastrado com o CPF: " + request.getCpf());
        }

        Cliente cliente = clienteMapper.toEntity(request);
        Cliente salvo = clienteRepository.save(cliente);
        log.info("Cliente criado com sucesso: id={}, email={}", salvo.getId(), salvo.getEmail());
        return clienteMapper.toResponse(salvo);
    }

    /**
     * Retorna a lista completa de clientes cadastrados.
     */
    @Transactional(readOnly = true)
    public List<ClienteResponse> listarTodos() {
        return clienteRepository.findAll()
                .stream()
                .map(clienteMapper::toResponse)
                .toList();
    }

    /**
     * Busca um cliente pelo ID ou lança 404.
     */
    @Transactional(readOnly = true)
    public ClienteResponse buscarPorId(Long id) {
        return clienteMapper.toResponse(buscarOuLancarExcecao(id));
    }

    /**
     * Atualiza os dados de um cliente existente.
     */
    @Transactional
    public ClienteResponse atualizar(Long id, ClienteRequest request) {
        log.info("Atualizando cliente: id={}", id);

        Cliente cliente = buscarOuLancarExcecao(id);

        // Verifica se outro cliente já usa o novo e-mail
        if (clienteRepository.existsByEmailAndIdNot(request.getEmail(), id)) {
            log.warn("Atualização de cliente id={} bloqueada — e-mail em uso: {}", id, request.getEmail());
            throw new BusinessException(
                    "Já existe outro cliente com o e-mail: " + request.getEmail());
        }

        // Verifica se outro cliente já usa o novo CPF
        if (clienteRepository.existsByCpfAndIdNot(request.getCpf(), id)) {
            log.warn("Atualização de cliente id={} bloqueada — CPF em uso: {}", id, request.getCpf());
            throw new BusinessException(
                    "Já existe outro cliente com o CPF: " + request.getCpf());
        }

        clienteMapper.updateEntityFromRequest(request, cliente);
        Cliente atualizado = clienteRepository.save(cliente);
        log.info("Cliente atualizado: id={}", atualizado.getId());
        return clienteMapper.toResponse(atualizado);
    }

    /**
     * Remove um cliente pelo ID.
     */
    @Transactional
    public void deletar(Long id) {
        log.info("Deletando cliente: id={}", id);
        buscarOuLancarExcecao(id);
        agendamentoRepository.deleteAll(agendamentoRepository.findByClienteId(id));
        clienteRepository.deleteById(id);
        log.info("Cliente deletado: id={}", id);
    }

    /**
     * Autentica por e-mail + senha (BCrypt). Retorna null se inválido.
     */
    @Nullable
    @Transactional(readOnly = true)
    public Cliente autenticarPorEmailESenha(String email, String senha) {
        return clienteRepository.findByEmail(email)
                .filter(c -> c.getSenha() != null && passwordEncoder.matches(senha, c.getSenha()))
                .orElse(null);
    }

    /**
     * Cadastra um novo cliente a partir dos dados básicos (usado no portal).
     * Recebe a senha em texto claro e a armazena hasheada com BCrypt.
     * E-mail ou CPF já existente: {@link #CADASTRO_RECUSADO_NO_PORTAL}, igual para os dois casos;
     * o log registra qual conflitou, com o CPF mascarado.
     */
    @Transactional
    public Cliente criarPeloPortal(String nome, String email, String telefone, String cpf, String senha) {

        if (clienteRepository.findByEmail(email).isPresent()) {
            log.warn("Cadastro pelo portal recusado — e-mail já cadastrado: {}", email);
            throw new BusinessException(CADASTRO_RECUSADO_NO_PORTAL);
        }

        if (clienteRepository.findByCpf(cpf).isPresent()) {
            log.warn("Cadastro pelo portal recusado — CPF já cadastrado: {}", mascararCpf(cpf));
            throw new BusinessException(CADASTRO_RECUSADO_NO_PORTAL);
        }

        Cliente cliente = Cliente.builder()
                .nome(nome)
                .email(email)
                .telefone(telefone)
                .cpf(cpf)
                .senha(passwordEncoder.encode(senha))
                .build();

        return clienteRepository.save(cliente);
    }

    /** CPF para o log: só os 2 últimos dígitos ({@code 12345678900} vira {@code *********00}). */
    static String mascararCpf(String cpf) {
        if (cpf == null || cpf.length() <= 2) {
            return "***";
        }
        return "*".repeat(cpf.length() - 2) + cpf.substring(cpf.length() - 2);
    }

    /**
     * Método auxiliar — busca o cliente ou lança ResourceNotFoundException.
     */
    private Cliente buscarOuLancarExcecao(Long id) {
        return clienteRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cliente", id));
    }
}