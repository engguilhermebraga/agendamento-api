package com.guilhermebraga.agendamento_api.service;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Link de ativação do portal: a clínica gera (painel ou API) e entrega ao cliente, que cria a
 * própria senha. Serve para quem foi cadastrado pela clínica (sem senha) e para redefinir a senha
 * de quem esqueceu.
 * <ul>
 *   <li>O código tem 256 bits aleatórios ({@link SecureRandom}): não dá para adivinhar.</li>
 *   <li>Só o hash SHA-256 vai para o banco; quem ler o banco não consegue usar o link.</li>
 *   <li>Vale por {@code agendamento.portal.ativacao-validade} (padrão 48 h) e uma única vez.
 *       Gerar outro anula o anterior.</li>
 * </ul>
 */
@Service
@Slf4j
public class AtivacaoPortalService {

    /** Mensagem única para link inexistente, vencido ou já usado: não revela qual dos casos. */
    public static final String LINK_INVALIDO =
            "Este link de ativação é inválido, já foi usado ou expirou. Peça um novo link à clínica.";

    private static final Duration VALIDADE_PADRAO = Duration.ofHours(48);
    private static final Duration VALIDADE_MINIMA = Duration.ofMinutes(1);
    private static final int BYTES_DO_CODIGO = 32;
    /** 32 bytes em Base64 URL sem preenchimento = 43 caracteres; acima disso nem consulta o banco. */
    private static final int TAMANHO_MAXIMO_CODIGO = 64;

    private final ClienteRepository clienteRepository;
    private final PasswordEncoder passwordEncoder;
    private final Duration validade;
    private final SecureRandom random = new SecureRandom();

    public AtivacaoPortalService(ClienteRepository clienteRepository,
                                 PasswordEncoder passwordEncoder,
                                 @Value("${agendamento.portal.ativacao-validade:48h}") Duration validade) {
        if (validade == null) {
            validade = VALIDADE_PADRAO; // variável definida, mas vazia
        }
        // Número sem unidade vira milissegundos ("48" = 48 ms): links já nasceriam vencidos
        if (validade.compareTo(VALIDADE_MINIMA) < 0) {
            throw new IllegalStateException("agendamento.portal.ativacao-validade (" + validade
                    + ") precisa ser de pelo menos 1 minuto. Informe a unidade, ex.: 48h, 30m ou 2d.");
        }
        this.clienteRepository = clienteRepository;
        this.passwordEncoder = passwordEncoder;
        this.validade = validade;
    }

    /** Código a entregar ao cliente (vai só no link) e até quando vale. */
    public record LinkGerado(String codigo, LocalDateTime validoAte, boolean redefinicao) {
    }

    /** Situação do acesso ao portal, para o painel. {@code linkValidoAte} é nulo sem link pendente. */
    public record AcessoPortal(boolean temSenha, LocalDateTime linkValidoAte) {
    }

    @Transactional
    public LinkGerado gerarLink(Long clienteId) {
        Cliente cliente = clienteRepository.findById(clienteId)
                .orElseThrow(() -> new ResourceNotFoundException("Cliente", clienteId));
        byte[] bytes = new byte[BYTES_DO_CODIGO];
        random.nextBytes(bytes);
        String codigo = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        LocalDateTime validoAte = LocalDateTime.now().plus(validade);

        cliente.setTokenAtivacaoHash(hash(codigo));
        cliente.setTokenAtivacaoExpiraEm(validoAte);
        clienteRepository.save(cliente);
        // Nunca registrar o código no log: quem lê o log ativaria a conta
        log.info("Link de acesso ao portal gerado para o cliente id={} (válido até {})", clienteId, validoAte);
        return new LinkGerado(codigo, validoAte, cliente.getSenha() != null);
    }

    @Transactional(readOnly = true)
    public AcessoPortal acesso(Long clienteId) {
        Cliente cliente = clienteRepository.findById(clienteId)
                .orElseThrow(() -> new ResourceNotFoundException("Cliente", clienteId));
        return new AcessoPortal(cliente.getSenha() != null, linkValido(cliente) ? cliente.getTokenAtivacaoExpiraEm() : null);
    }

    /** Cliente dono do link, se o código existe e ainda vale. Só consulta, sem travar a linha. */
    @Transactional(readOnly = true)
    public Optional<Cliente> clienteDoLink(String codigo) {
        if (!formatoAceito(codigo)) {
            return Optional.empty();
        }
        return clienteRepository.readByTokenAtivacaoHash(hash(codigo)).filter(this::linkValido);
    }

    /**
     * Define a senha do cliente dono do link e anula o link.
     *
     * @throws BusinessException link inválido ({@link #LINK_INVALIDO}) ou senha fora das regras
     */
    @Transactional
    public Cliente ativar(String codigo, String senha, String confirmacao) {
        Optional<Cliente> dono = formatoAceito(codigo)
                ? clienteRepository.findByTokenAtivacaoHash(hash(codigo)).filter(this::linkValido)
                : Optional.empty();
        Cliente cliente = dono.orElseThrow(() -> new BusinessException(LINK_INVALIDO));
        SenhaDoPortal.validar(senha, confirmacao);
        cliente.setSenha(passwordEncoder.encode(senha));
        cliente.setTokenAtivacaoHash(null);
        cliente.setTokenAtivacaoExpiraEm(null);
        Cliente salvo = clienteRepository.save(cliente);
        log.info("Acesso ao portal ativado pelo link: cliente id={}", salvo.getId());
        return salvo;
    }

    private static boolean formatoAceito(String codigo) {
        return codigo != null && !codigo.isBlank() && codigo.length() <= TAMANHO_MAXIMO_CODIGO;
    }

    private boolean linkValido(Cliente cliente) {
        return cliente.getTokenAtivacaoHash() != null && cliente.getTokenAtivacaoExpiraEm() != null
                && LocalDateTime.now().isBefore(cliente.getTokenAtivacaoExpiraEm());
    }

    static String hash(String codigo) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(codigo.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível na JVM", e);
        }
    }
}
