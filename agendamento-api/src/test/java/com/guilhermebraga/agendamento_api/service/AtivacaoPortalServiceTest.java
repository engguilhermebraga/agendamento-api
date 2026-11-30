package com.guilhermebraga.agendamento_api.service;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static java.time.temporal.ChronoUnit.SECONDS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AtivacaoPortalService — link de uso único para criar ou redefinir a senha do portal")
class AtivacaoPortalServiceTest {

    @Mock private ClienteRepository clienteRepository;
    @Mock private PasswordEncoder passwordEncoder;

    private AtivacaoPortalService service;
    private Cliente cliente;

    @BeforeEach
    void setUp() {
        service = new AtivacaoPortalService(clienteRepository, passwordEncoder, Duration.ofHours(48));
        cliente = Cliente.builder().id(7L).nome("Maria Souza").email("maria@teste.com")
                .telefone("98999990000").cpf("12312312312").build();
    }

    private void comLinkPendente(String codigo, LocalDateTime expira) {
        cliente.setTokenAtivacaoHash(AtivacaoPortalService.hash(codigo));
        cliente.setTokenAtivacaoExpiraEm(expira);
        // a página só consulta (readBy, sem trava); a ativação trava a linha (findBy)
        lenient().when(clienteRepository.readByTokenAtivacaoHash(AtivacaoPortalService.hash(codigo)))
                .thenReturn(Optional.of(cliente));
        lenient().when(clienteRepository.findByTokenAtivacaoHash(AtivacaoPortalService.hash(codigo)))
                .thenReturn(Optional.of(cliente));
    }

    @Test
    @DisplayName("gerar: o banco guarda só o hash do código, com validade de 48 h; cada link é diferente")
    void gerarGuardaSoOHash() {
        when(clienteRepository.findById(7L)).thenReturn(Optional.of(cliente));

        AtivacaoPortalService.LinkGerado primeiro = service.gerarLink(7L);
        String hashDoPrimeiro = cliente.getTokenAtivacaoHash();
        AtivacaoPortalService.LinkGerado segundo = service.gerarLink(7L);

        assertThat(primeiro.codigo()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(hashDoPrimeiro).hasSize(64).isEqualTo(AtivacaoPortalService.hash(primeiro.codigo()))
                .isNotEqualTo(primeiro.codigo());
        assertThat(segundo.codigo()).isNotEqualTo(primeiro.codigo());
        // o segundo link substitui o primeiro: o hash gravado agora é o do segundo
        assertThat(cliente.getTokenAtivacaoHash()).isEqualTo(AtivacaoPortalService.hash(segundo.codigo()));
        assertThat(segundo.validoAte()).isCloseTo(LocalDateTime.now().plusHours(48), within(5, SECONDS));
        assertThat(segundo.redefinicao()).isFalse();
    }

    @Test
    @DisplayName("gerar para quem já tem senha marca o link como redefinição; cliente inexistente → 404")
    void gerarRedefinicaoEInexistente() {
        cliente.setSenha("$2a$hash");
        when(clienteRepository.findById(7L)).thenReturn(Optional.of(cliente));
        when(clienteRepository.findById(99L)).thenReturn(Optional.empty());

        assertThat(service.gerarLink(7L).redefinicao()).isTrue();
        assertThatThrownBy(() -> service.gerarLink(99L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("link vencido, ausente, em branco ou grande demais não acha cliente")
    void linkInvalido() {
        comLinkPendente("vencido", LocalDateTime.now().minusMinutes(1));

        assertThat(service.clienteDoLink("vencido")).isEmpty();
        assertThat(service.clienteDoLink(null)).isEmpty();
        assertThat(service.clienteDoLink("  ")).isEmpty();
        assertThat(service.clienteDoLink("x".repeat(65))).isEmpty();
        verify(clienteRepository, never()).readByTokenAtivacaoHash(AtivacaoPortalService.hash("x".repeat(65)));
        verify(clienteRepository, never()).findByTokenAtivacaoHash(anyString()); // mostrar a página não trava
    }

    @Test
    @DisplayName("ativar: grava a senha com BCrypt e anula o link (uso único)")
    void ativarDefineSenhaEAnulaLink() {
        comLinkPendente("codigo-ok", LocalDateTime.now().plusHours(1));
        when(passwordEncoder.encode("segredo1")).thenReturn("$2a$hash-novo");
        when(clienteRepository.save(any(Cliente.class))).thenAnswer(i -> i.getArgument(0));

        Cliente ativado = service.ativar("codigo-ok", "segredo1", "segredo1");

        verify(clienteRepository).findByTokenAtivacaoHash(AtivacaoPortalService.hash("codigo-ok")); // com trava

        assertThat(ativado.getSenha()).isEqualTo("$2a$hash-novo");
        assertThat(ativado.getTokenAtivacaoHash()).isNull();
        assertThat(ativado.getTokenAtivacaoExpiraEm()).isNull();
    }

    @Test
    @DisplayName("ativar com link inválido → mensagem genérica; senha fora das regras mantém o link")
    void ativarComErro() {
        assertThatThrownBy(() -> service.ativar("nao-existe", "segredo1", "segredo1"))
                .isInstanceOf(BusinessException.class).hasMessage(AtivacaoPortalService.LINK_INVALIDO);

        comLinkPendente("codigo-ok", LocalDateTime.now().plusHours(1));
        assertThatThrownBy(() -> service.ativar("codigo-ok", "123", "123"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("pelo menos 6");
        assertThat(cliente.getTokenAtivacaoHash()).isNotNull();
        verify(passwordEncoder, never()).encode(anyString());
    }

    @Test
    @DisplayName("validade: vazia usa 48 h; abaixo de 1 minuto (ex.: \"48\" sem unidade = 48 ms) impede a aplicação de subir")
    void validadeConfigurada() {
        when(clienteRepository.findById(7L)).thenReturn(Optional.of(cliente));
        assertThat(new AtivacaoPortalService(clienteRepository, passwordEncoder, null).gerarLink(7L).validoAte())
                .isCloseTo(LocalDateTime.now().plusHours(48), within(5, SECONDS));
        assertThatThrownBy(() -> new AtivacaoPortalService(clienteRepository, passwordEncoder, Duration.ZERO))
                .hasMessageContaining("ativacao-validade");
        assertThatThrownBy(() -> new AtivacaoPortalService(clienteRepository, passwordEncoder, Duration.ofMillis(48)))
                .hasMessageContaining("48h");
    }
}
