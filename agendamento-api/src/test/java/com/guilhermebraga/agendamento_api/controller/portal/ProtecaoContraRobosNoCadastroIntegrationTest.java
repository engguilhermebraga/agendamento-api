package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.config.ArmadilhaDeRobosConfig;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.security.ArmadilhaDeRobos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.Instant;

import static com.guilhermebraga.agendamento_api.controller.portal.CadastroAbertoNosTestes.cadastroAberto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Proteção contra robôs no cadastro do portal (gate B7): campo-isca e tempo mínimo (3 s, o padrão),
 * com a mesma mensagem nas duas armadilhas. Limite de cadastro baixo só neste contexto, para ver que a
 * recusa conta; cada teste usa IPs e e-mails próprios.
 */
@SpringBootTest
@Transactional
@TestPropertySource(properties = "agendamento.limite.cadastro-ip=2/1h")
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Proteção contra robôs no cadastro do portal — campo-isca e tempo mínimo")
class ProtecaoContraRobosNoCadastroIntegrationTest {

    private static final String ATRIBUTO =
            ArmadilhaDeRobos.atributoDaSessao(ArmadilhaDeRobosConfig.CADASTRO_DO_PORTAL);

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static RequestPostProcessor ip(String endereco) {
        return requisicao -> {
            requisicao.setRemoteAddr(endereco);
            return requisicao;
        };
    }

    private static MockHttpServletRequestBuilder cadastro(String endereco, String email, String cpf) {
        return post("/portal/cadastro").with(csrf()).with(ip(endereco))
                .param("nome", "Pessoa Robo").param("email", email)
                .param("telefone", "98999992222").param("cpf", cpf)
                .param("senha", "senha123").param("confirmarSenha", "senha123");
    }

    /** Recusado pela proteção: mesma página, mensagem genérica, nada criado, ninguém logado e sem dado no log. */
    private void recusadoComoRobo(ResultActions resposta, MockHttpSession sessao, String email, String cpf,
                                  CapturedOutput saida, int inicioDoLog, String motivo) throws Exception {
        resposta.andExpect(status().isOk())
                .andExpect(view().name("portal/cadastro"))
                .andExpect(model().attribute("mensagemErro", PortalHomeController.CADASTRO_RECUSADO_CONTRA_ROBOS))
                .andExpect(content().string(containsString(PortalHomeController.CADASTRO_RECUSADO_CONTRA_ROBOS)))
                .andExpect(content().string(not(containsString(email))))
                .andExpect(content().string(not(containsString(cpf))));
        assertThat(clienteRepository.findByEmail(email)).isEmpty();
        assertThat(sessao.getAttribute("clienteLogado")).isNull();
        assertThat(saida.getAll().substring(inicioDoLog))
                .contains("Cadastro pelo portal recusado pela proteção contra robôs (" + motivo + ")")
                .doesNotContain(email)
                .doesNotContain(cpf);
    }

    @Test
    @DisplayName("a página do cadastro traz o campo-isca escondido e marca a hora de abertura na sessão")
    void paginaTrazOCampoIsca() throws Exception {
        MockHttpSession sessao = new MockHttpSession();
        mockMvc.perform(get("/portal/cadastro").session(sessao))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"" + PortalHomeController.CAMPO_ISCA + "\"")))
                .andExpect(content().string(containsString("class=\"campo-extra\" aria-hidden=\"true\"")))
                .andExpect(content().string(containsString("tabindex=\"-1\" autocomplete=\"off\"")))
                .andExpect(content().string(not(containsString("Campo-isca"))));
        assertThat(sessao.getAttribute(ATRIBUTO)).isInstanceOf(Instant.class);
    }

    @Test
    @DisplayName("campo-isca preenchido: recusado com a mensagem genérica, mesmo com o tempo cumprido")
    void campoIscaPreenchido(CapturedOutput saida) throws Exception {
        int inicioDoLog = saida.getAll().length();
        MockHttpSession sessao = new MockHttpSession();
        recusadoComoRobo(mockMvc.perform(cadastro("10.7.0.1", "isca@teste.com", "72000000001")
                        .with(cadastroAberto()).session(sessao).param(PortalHomeController.CAMPO_ISCA, "https://spam.example")),
                sessao, "isca@teste.com", "72000000001", saida, inicioDoLog, "campo-isca preenchido");
    }

    @Test
    @DisplayName("enviado logo depois de abrir o formulário (antes de 3 s): recusado com a mesma mensagem")
    void rapidoDemais(CapturedOutput saida) throws Exception {
        int inicioDoLog = saida.getAll().length();
        MockHttpSession sessao = new MockHttpSession();
        mockMvc.perform(get("/portal/cadastro").session(sessao)).andExpect(status().isOk());

        recusadoComoRobo(mockMvc.perform(cadastro("10.7.0.2", "rapido@teste.com", "72000000002").session(sessao)),
                sessao, "rapido@teste.com", "72000000002", saida, inicioDoLog, "envio antes do tempo mínimo");
    }

    @Test
    @DisplayName("envio sem abrir o formulário: recusado com a mesma mensagem; a página volta com o tempo zerado")
    void semAbrirOFormulario(CapturedOutput saida) throws Exception {
        int inicioDoLog = saida.getAll().length();
        MockHttpSession sessao = new MockHttpSession();
        recusadoComoRobo(mockMvc.perform(cadastro("10.7.0.3", "direto@teste.com", "72000000003").session(sessao)),
                sessao, "direto@teste.com", "72000000003", saida, inicioDoLog, "envio sem abrir o formulário antes");

        // A página que voltou conta como formulário aberto: quem reenvia depois do tempo mínimo passa
        Instant reaberto = (Instant) sessao.getAttribute(ATRIBUTO);
        assertThat(reaberto).isNotNull();
        sessao.setAttribute(ATRIBUTO, reaberto.minus(Duration.ofSeconds(5)));
        mockMvc.perform(cadastro("10.7.0.3", "direto@teste.com", "72000000003").session(sessao))
                .andExpect(redirectedUrl("/portal"));
        assertThat(clienteRepository.findByEmail("direto@teste.com")).isPresent();
    }

    @Test
    @DisplayName("pessoa: abre o formulário, leva mais de 3 s e cadastra; a hora sai da sessão")
    void pessoaCadastra() throws Exception {
        MockHttpSession sessao = new MockHttpSession();
        mockMvc.perform(get("/portal/cadastro").session(sessao)).andExpect(status().isOk());
        // Simula os segundos de preenchimento, sem esperar de verdade
        sessao.setAttribute(ATRIBUTO, ((Instant) sessao.getAttribute(ATRIBUTO)).minus(Duration.ofSeconds(4)));

        mockMvc.perform(cadastro("10.7.0.4", "pessoa@teste.com", "72000000004").session(sessao)
                        .param(PortalHomeController.CAMPO_ISCA, ""))
                .andExpect(redirectedUrl("/portal"));

        assertThat(clienteRepository.findByEmail("pessoa@teste.com")).isPresent();
        assertThat(sessao.getAttribute("clienteLogado")).isNotNull();
        assertThat(sessao.getAttribute(ATRIBUTO)).isNull();
    }

    @Test
    @DisplayName("a recusa conta no limite por IP: depois de 2 recusas, o 3º envio recebe 429 mesmo sendo de pessoa")
    void recusaContaNoLimite() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(cadastro("10.7.0.5", "robo" + i + "@teste.com", "7200000001" + i)
                            .param(PortalHomeController.CAMPO_ISCA, "x"))
                    .andExpect(status().isOk())
                    .andExpect(model().attribute("mensagemErro", PortalHomeController.CADASTRO_RECUSADO_CONTRA_ROBOS));
        }
        mockMvc.perform(cadastro("10.7.0.5", "depois@teste.com", "72000000020").with(cadastroAberto()))
                .andExpect(status().isTooManyRequests());
        assertThat(clienteRepository.findByEmail("depois@teste.com")).isEmpty();
    }
}
