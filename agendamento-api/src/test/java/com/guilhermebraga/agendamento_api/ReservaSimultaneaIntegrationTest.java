package com.guilhermebraga.agendamento_api;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.entity.Profissional;
import com.guilhermebraga.agendamento_api.entity.Servico;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.repository.AgendamentoRepository;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.repository.ProfissionalRepository;
import com.guilhermebraga.agendamento_api.repository.ServicoRepository;
import com.guilhermebraga.agendamento_api.service.AgendamentoService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Duas reservas do mesmo horário ao mesmo tempo: a linha do profissional fica travada durante a
 * reserva, então a segunda espera a primeira gravar, enxerga o conflito e é recusada.
 * Sem @Transactional: cada reserva precisa da própria transação, como em duas requisições reais.
 */
@SpringBootTest
@DisplayName("Reserva simultânea do mesmo horário")
class ReservaSimultaneaIntegrationTest {

    @Autowired private AgendamentoService agendamentoService;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ProfissionalRepository profissionalRepository;
    @Autowired private ServicoRepository servicoRepository;
    @Autowired private AgendamentoRepository agendamentoRepository;

    private final List<Cliente> clientes = new ArrayList<>();
    private Profissional profissional;
    private Servico servico;

    @BeforeEach
    void setUp() {
        for (int i = 0; i < 2; i++) {
            clientes.add(clienteRepository.save(Cliente.builder().nome("Cliente Simultaneo " + i)
                    .email("simultaneo" + i + "@teste.com").telefone("9899999100" + i).cpf("2020202020" + i).build()));
        }
        profissional = profissionalRepository.save(Profissional.builder().nome("Prof Simultaneo")
                .especialidade("Corte").email("prof.simultaneo@teste.com").telefone("98999991100").build());
        servico = servicoRepository.save(Servico.builder().nome("Servico Simultaneo").duracaoMinutos(30)
                .preco(new BigDecimal("30.00")).build());
    }

    @AfterEach
    void limpar() {
        agendamentoRepository.deleteAll(agendamentoRepository.findByProfissionalId(profissional.getId()));
        profissionalRepository.delete(profissional);
        servicoRepository.delete(servico);
        clienteRepository.deleteAll(clientes);
    }

    @Test
    @Timeout(30)
    @DisplayName("só uma das duas reservas simultâneas é gravada; a outra recebe o aviso de conflito")
    void apenasUmaReservaGanha() throws Exception {
        LocalDateTime horario = LocalDateTime.now().plusDays(3).withHour(10).withMinute(0).withSecond(0).withNano(0);
        CountDownLatch largada = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> resultados = new ArrayList<>();
            for (Cliente c : clientes) {
                resultados.add(pool.submit(() -> {
                    largada.await();
                    try {
                        agendamentoService.criarPeloPortal(c.getId(), profissional.getId(), servico.getId(), horario);
                        return true;
                    } catch (BusinessException e) {
                        return false;
                    }
                }));
            }
            largada.countDown();

            int gravadas = 0;
            for (Future<Boolean> r : resultados) {
                if (r.get()) {
                    gravadas++;
                }
            }
            assertThat(gravadas).isEqualTo(1);
            assertThat(agendamentoRepository.findByProfissionalId(profissional.getId())).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }
}
