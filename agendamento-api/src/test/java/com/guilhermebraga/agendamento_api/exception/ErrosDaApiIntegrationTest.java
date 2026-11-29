package com.guilhermebraga.agendamento_api.exception;

import com.guilhermebraga.agendamento_api.service.ClienteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Respostas de erro da API: status certo para erros do cliente e nenhum detalhe interno
 * (mensagem da exceção, SQL, classes) no corpo.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@WithMockUser(roles = "ADMIN")
@DisplayName("GlobalExceptionHandler — erros da API sem vazar detalhes")
class ErrosDaApiIntegrationTest {

    private static final String CLIENTE_VALIDO = """
            {"nome":"João da Silva","email":"joao@email.com","telefone":"98988887777","cpf":"12345678900"}
            """;

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private ClienteService clienteService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static String corpo(MvcResult resultado) {
        return new String(resultado.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("JSON mal formatado → 400 sem a mensagem do Jackson")
    void jsonInvalidoDa400() throws Exception {
        MvcResult resultado = mockMvc.perform(post("/api/v1/clientes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.mensagem").value("Corpo da requisição ausente ou com JSON inválido."))
                .andReturn();

        assertThat(corpo(resultado)).doesNotContainIgnoringCase("jackson").doesNotContain("JSON parse");
    }

    @Test
    @DisplayName("ID com tipo errado → 400 citando só o nome do parâmetro")
    void idComTipoErradoDa400() throws Exception {
        MvcResult resultado = mockMvc.perform(get("/api/v1/clientes/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("Parâmetro 'id' com valor inválido."))
                .andReturn();

        assertThat(corpo(resultado)).doesNotContain("NumberFormatException").doesNotContain("java.lang");
    }

    @Test
    @DisplayName("Status inexistente no PATCH → 400")
    void statusInexistenteDa400() throws Exception {
        mockMvc.perform(patch("/api/v1/agendamentos/1/status").param("status", "INVENTADO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("Parâmetro 'status' com valor inválido."));
    }

    @Test
    @DisplayName("Parâmetro obrigatório ausente → 400")
    void parametroAusenteDa400() throws Exception {
        mockMvc.perform(patch("/api/v1/agendamentos/1/status"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("Parâmetro obrigatório 'status' ausente."));
    }

    @Test
    @DisplayName("Content-Type não suportado → 415")
    void tipoDeConteudoNaoSuportadoDa415() throws Exception {
        mockMvc.perform(post("/api/v1/clientes")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(CLIENTE_VALIDO))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.mensagem").value("Tipo de conteúdo não suportado. Use application/json."));
    }

    @Test
    @DisplayName("Campo com dois erros de validação → 400 com as duas mensagens (antes dava 500)")
    void campoComDoisErrosDa400() throws Exception {
        // nome "" quebra @NotBlank e @Size ao mesmo tempo
        mockMvc.perform(post("/api/v1/clientes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CLIENTE_VALIDO.replace("João da Silva", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("Erro de validação"))
                // mensagens em ordem alfabética, para a resposta não mudar de uma execução para outra
                .andExpect(jsonPath("$.detalhes.nome")
                        .value("O nome deve ter entre 3 e 100 caracteres.; O nome é obrigatório."));
    }

    @Test
    @DisplayName("Violação de integridade no banco → 409 sem o SQL")
    void violacaoDeIntegridadeDa409(CapturedOutput saida) throws Exception {
        doThrow(new DataIntegrityViolationException(
                "could not execute statement [delete from clientes where id=?]; constraint [FK_AGENDAMENTO_CLIENTE]"))
                .when(clienteService).deletar(1L);

        MvcResult resultado = mockMvc.perform(delete("/api/v1/clientes/1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value(GlobalExceptionHandler.MENSAGEM_INTEGRIDADE))
                .andReturn();

        assertThat(corpo(resultado)).doesNotContain("delete from").doesNotContain("FK_AGENDAMENTO_CLIENTE");
        // a mensagem do banco pode trazer dados pessoais (e-mail, CPF duplicado): fora do log em WARN
        assertThat(saida.getOut())
                .contains("Violação de integridade em DELETE /api/v1/clientes/1")
                .doesNotContain("FK_AGENDAMENTO_CLIENTE");
    }

    @Test
    @DisplayName("Erro inesperado → 500 genérico com referência, e a exceção só no log")
    void erroInesperadoNaoVazaMensagem(CapturedOutput saida) throws Exception {
        when(clienteService.listarTodos())
                .thenThrow(new IllegalStateException("conexão recusada em db-interno:3306 usuario=root"));

        MvcResult resultado = mockMvc.perform(get("/api/v1/clientes"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.mensagem").value(GlobalExceptionHandler.MENSAGEM_ERRO_INTERNO))
                .andExpect(jsonPath("$.referencia").value(matchesPattern("[0-9a-f-]{36}")))
                .andReturn();

        String body = corpo(resultado);
        assertThat(body).doesNotContain("db-interno").doesNotContain("IllegalStateException");

        String referencia = com.jayway.jsonpath.JsonPath.read(body, "$.referencia");
        assertThat(saida.getOut())
                .contains("Erro inesperado em GET /api/v1/clientes (referência " + referencia + ")")
                .contains("conexão recusada em db-interno:3306");
    }

    @Test
    @DisplayName("Login com JSON inválido → 400 no formato da API")
    void loginComJsonInvalidoDa400() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("Corpo da requisição ausente ou com JSON inválido."));
    }

    @Test
    @DisplayName("Login sem senha → 400 com o campo")
    void loginSemSenhaDa400() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detalhes.senha").value("A senha é obrigatória."));
    }

    @Test
    @DisplayName("Login recusado → 401 com mensagem genérica (não diz se o usuário existe)")
    void loginRecusadoDa401() throws Exception {
        for (String usuario : new String[] {"admin", "nao-existe"}) {
            mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + usuario + "\",\"senha\":\"senha-errada\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.mensagem").value(GlobalExceptionHandler.MENSAGEM_LOGIN_RECUSADO));
        }
    }

    @Test
    @DisplayName("Recurso não encontrado e regra de negócio continuam com a mensagem de domínio")
    void errosDeDominioMantemMensagem() throws Exception {
        when(clienteService.buscarPorId(9L)).thenThrow(new ResourceNotFoundException("Cliente", 9L));
        doThrow(new BusinessException("Já existe um cliente com este e-mail.")).when(clienteService).deletar(2L);

        mockMvc.perform(get("/api/v1/clientes/9"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensagem").value("Cliente com ID 9 não encontrado(a)."));
        mockMvc.perform(delete("/api/v1/clientes/2"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value("Já existe um cliente com este e-mail."));
    }
}
