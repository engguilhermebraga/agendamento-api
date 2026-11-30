package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.dto.request.ClienteRequest;
import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.service.AtivacaoPortalService;
import com.guilhermebraga.agendamento_api.service.ClienteService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A clínica mexe no cliente (gera outro link ou edita o cadastro) enquanto ele ativa a conta.
 * A requisição da clínica carregou o cliente antes da ativação gravar; ao salvar, ela não pode
 * devolver a senha antiga (nula) por cima da senha que o cliente acabou de criar.
 * Sem @Transactional: cada lado precisa da própria transação, como em duas requisições reais.
 */
@SpringBootTest
@DisplayName("Ativação ao mesmo tempo que a clínica mexe no cliente")
class AtivacaoConcorrenteIntegrationTest {

    @Autowired private AtivacaoPortalService ativacaoPortalService;
    @Autowired private ClienteService clienteService;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private PlatformTransactionManager transactionManager;

    private Long id;

    @BeforeEach
    void setUp() {
        id = clienteRepository.save(Cliente.builder().nome("Cliente Concorrente").email("concorrente@teste.com")
                .telefone("98999994444").cpf("44433322211").build()).getId();
    }

    @AfterEach
    void limpar() {
        clienteRepository.deleteById(id);
    }

    /** Roda {@code clinica} numa transação que já tinha carregado o cliente antes de o cliente ativar. */
    private void clinicaComCopiaAntiga(String codigo, Runnable clinica) {
        TransactionTemplate requisicaoDaClinica = new TransactionTemplate(transactionManager);
        TransactionTemplate requisicaoDoCliente = new TransactionTemplate(transactionManager);
        requisicaoDoCliente.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        requisicaoDaClinica.executeWithoutResult(s -> {
            assertThat(clienteRepository.findById(id).orElseThrow().getSenha()).isNull(); // cópia carregada
            requisicaoDoCliente.executeWithoutResult(s2 ->
                    ativacaoPortalService.ativar(codigo, "senhanova", "senhanova"));
            clinica.run();
        });
    }

    @Test
    @DisplayName("gerar outro link no meio da ativação não apaga a senha criada")
    void gerarLinkNaoApagaSenha() {
        String codigo = ativacaoPortalService.gerarLink(id).codigo();

        clinicaComCopiaAntiga(codigo, () -> ativacaoPortalService.gerarLink(id));

        Cliente depois = clienteRepository.findById(id).orElseThrow();
        assertThat(depois.getSenha()).isNotNull();
        assertThat(passwordEncoder.matches("senhanova", depois.getSenha())).isTrue();
    }

    @Test
    @DisplayName("editar o cadastro no meio da ativação não apaga a senha criada")
    void editarNaoApagaSenha() {
        String codigo = ativacaoPortalService.gerarLink(id).codigo();

        clinicaComCopiaAntiga(codigo, () -> clienteService.atualizar(id, ClienteRequest.builder()
                .nome("Cliente Concorrente Editado").email("concorrente@teste.com")
                .telefone("98999994444").cpf("44433322211").build()));

        Cliente depois = clienteRepository.findById(id).orElseThrow();
        assertThat(depois.getNome()).isEqualTo("Cliente Concorrente Editado");
        assertThat(depois.getSenha()).isNotNull();
        assertThat(depois.getTokenAtivacaoHash()).isNull();
    }
}
