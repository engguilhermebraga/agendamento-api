package com.guilhermebraga.agendamento_api.security;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.entity.Profissional;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.repository.ProfissionalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * O log do cadastro e da edição de clientes e profissionais não leva CPF nem e-mail completos
 * (gate de segurança, item E4). Antes, a API e o painel registravam os dois por inteiro, inclusive
 * no sucesso ({@code Cliente criado com sucesso: id=…, email=…}).
 * <p>
 * Cada teste lê só o trecho do log que ele mesmo produziu e confere as duas coisas: o dado completo
 * não aparece, e a versão mascarada (ou o id) aparece, para o log continuar útil.
 */
@SpringBootTest
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@WithMockUser(roles = "ADMIN")
@DisplayName("Logs sem CPF nem e-mail completos (cadastro e edição pela API e pelo painel)")
class LogsSemDadosPessoaisIntegrationTest {

    private static final String EMAIL_CLIENTE = "existente.log@teste.com";
    private static final String CPF_CLIENTE = "70000000055";
    private static final String EMAIL_PROFISSIONAL = "profissional.log@teste.com";

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ProfissionalRepository profissionalRepository;

    private MockMvc mockMvc;
    private Cliente outroCliente;
    private Profissional outroProfissional;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        clienteRepository.save(Cliente.builder().nome("Cliente Existente Log").email(EMAIL_CLIENTE)
                .telefone("98999990000").cpf(CPF_CLIENTE).build());
        outroCliente = clienteRepository.save(Cliente.builder().nome("Outro Cliente Log")
                .email("outro.log@teste.com").telefone("98999990001").cpf("70000000056").build());
        profissionalRepository.save(Profissional.builder().nome("Profissional Existente Log")
                .especialidade("Fisioterapia").email(EMAIL_PROFISSIONAL).telefone("98999990002").build());
        outroProfissional = profissionalRepository.save(Profissional.builder().nome("Outro Profissional Log")
                .especialidade("Fisioterapia").email("outro.profissional.log@teste.com").telefone("98999990003").build());
    }

    private static String clienteJson(String email, String cpf) {
        return """
                {"nome":"Cliente Novo Log","email":"%s","telefone":"98999991111","cpf":"%s"}
                """.formatted(email, cpf);
    }

    private static String profissionalJson(String email) {
        return """
                {"nome":"Profissional Novo Log","especialidade":"Fisioterapia","email":"%s","telefone":"98999992222"}
                """.formatted(email);
    }

    @Nested
    @DisplayName("Clientes pela API")
    class ClientesPelaApi {

        @Test
        @DisplayName("cadastro com sucesso: o log tem o e-mail mascarado e o id, sem o e-mail nem o CPF")
        void cadastroComSucesso(CapturedOutput saida) throws Exception {
            int inicio = saida.getAll().length();

            mockMvc.perform(post("/api/v1/clientes").contentType(MediaType.APPLICATION_JSON)
                            .content(clienteJson("novo.cliente.log@teste.com", "70000000057")))
                    .andExpect(status().isCreated());

            assertThat(saida.getAll().substring(inicio))
                    .contains("Criando cliente: n***@teste.com")
                    .contains("Cliente criado com sucesso: id=")
                    .doesNotContain("novo.cliente.log").doesNotContain("70000000057");
        }

        @Test
        @DisplayName("e-mail ou CPF já cadastrado: o log diz qual conflitou, só com o dado mascarado")
        void cadastroDuplicado(CapturedOutput saida) throws Exception {
            int inicio = saida.getAll().length();

            mockMvc.perform(post("/api/v1/clientes").contentType(MediaType.APPLICATION_JSON)
                            .content(clienteJson(EMAIL_CLIENTE, "70000000058")))
                    .andExpect(status().isConflict());
            mockMvc.perform(post("/api/v1/clientes").contentType(MediaType.APPLICATION_JSON)
                            .content(clienteJson("mais.um.log@teste.com", CPF_CLIENTE)))
                    .andExpect(status().isConflict());

            assertThat(saida.getAll().substring(inicio))
                    .contains("e-mail já existe: e***@teste.com")
                    .contains("CPF já existe: *********55")
                    .doesNotContain(EMAIL_CLIENTE).doesNotContain(CPF_CLIENTE)
                    .doesNotContain("mais.um.log").doesNotContain("70000000058");
        }

        @Test
        @DisplayName("edição com e-mail ou CPF de outro cliente: o log tem só o id")
        void edicaoComDadoDeOutroCliente(CapturedOutput saida) throws Exception {
            int inicio = saida.getAll().length();
            Long id = outroCliente.getId();

            mockMvc.perform(put("/api/v1/clientes/{id}", id).contentType(MediaType.APPLICATION_JSON)
                            .content(clienteJson(EMAIL_CLIENTE, "70000000056")))
                    .andExpect(status().isConflict());
            mockMvc.perform(put("/api/v1/clientes/{id}", id).contentType(MediaType.APPLICATION_JSON)
                            .content(clienteJson("outro.log@teste.com", CPF_CLIENTE)))
                    .andExpect(status().isConflict());

            assertThat(saida.getAll().substring(inicio))
                    .contains("Atualização de cliente id=" + id + " bloqueada — e-mail em uso por outro cliente")
                    .contains("Atualização de cliente id=" + id + " bloqueada — CPF em uso por outro cliente")
                    .doesNotContain(EMAIL_CLIENTE).doesNotContain(CPF_CLIENTE)
                    .doesNotContain("outro.log@").doesNotContain("70000000056");
        }
    }

    @Nested
    @DisplayName("Profissionais pela API")
    class ProfissionaisPelaApi {

        @Test
        @DisplayName("cadastro com sucesso e duplicado: e-mail só mascarado; sucesso só com o id")
        void cadastro(CapturedOutput saida) throws Exception {
            int inicio = saida.getAll().length();

            mockMvc.perform(post("/api/v1/profissionais").contentType(MediaType.APPLICATION_JSON)
                            .content(profissionalJson("novo.profissional.log@teste.com")))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/profissionais").contentType(MediaType.APPLICATION_JSON)
                            .content(profissionalJson(EMAIL_PROFISSIONAL)))
                    .andExpect(status().isConflict());

            assertThat(saida.getAll().substring(inicio))
                    .contains("Criando profissional: n***@teste.com")
                    .contains("Profissional criado com sucesso: id=")
                    .contains("e-mail já existe: p***@teste.com")
                    .doesNotContain("novo.profissional.log").doesNotContain(EMAIL_PROFISSIONAL);
        }

        @Test
        @DisplayName("edição com e-mail de outro profissional: o log tem só o id")
        void edicaoComEmailDeOutroProfissional(CapturedOutput saida) throws Exception {
            int inicio = saida.getAll().length();
            Long id = outroProfissional.getId();

            mockMvc.perform(put("/api/v1/profissionais/{id}", id).contentType(MediaType.APPLICATION_JSON)
                            .content(profissionalJson(EMAIL_PROFISSIONAL)))
                    .andExpect(status().isConflict());

            assertThat(saida.getAll().substring(inicio))
                    .contains("Atualização de profissional id=" + id + " bloqueada — e-mail em uso por outro profissional")
                    .doesNotContain(EMAIL_PROFISSIONAL);
        }
    }

    @Nested
    @DisplayName("Clientes pelo painel")
    class ClientesPeloPainel {

        @Test
        @DisplayName("cadastro com sucesso e duplicado em /web/clientes: nada de e-mail nem CPF completos no log")
        void cadastro(CapturedOutput saida) throws Exception {
            int inicio = saida.getAll().length();

            mockMvc.perform(post("/web/clientes/salvar").with(csrf())
                            .param("nome", "Cliente Painel Log").param("email", "painel.log@teste.com")
                            .param("telefone", "98999993333").param("cpf", "70000000059"))
                    .andExpect(redirectedUrl("/web/clientes"));
            mockMvc.perform(post("/web/clientes/salvar").with(csrf())
                            .param("nome", "Cliente Painel Log").param("email", "painel.outro.log@teste.com")
                            .param("telefone", "98999993333").param("cpf", CPF_CLIENTE))
                    .andExpect(redirectedUrl("/web/clientes"));

            assertThat(saida.getAll().substring(inicio))
                    .contains("Criando cliente: p***@teste.com")
                    .contains("Cliente criado com sucesso: id=")
                    .contains("CPF já existe: *********55")
                    .doesNotContain("painel.log@").doesNotContain("70000000059")
                    .doesNotContain("painel.outro.log").doesNotContain(CPF_CLIENTE);
        }
    }
}
