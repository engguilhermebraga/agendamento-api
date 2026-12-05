package com.guilhermebraga.agendamento_api.controller.portal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.service.AtivacaoPortalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDateTime;

import static com.guilhermebraga.agendamento_api.controller.portal.CadastroAbertoNosTestes.cadastroAberto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fluxo completo: a clínica gera o link no painel (ou pela API), o cliente abre, cria a senha e
 * entra; depois faz login normalmente. O link vale uma vez, vence e é anulado por um novo.
 */
@SpringBootTest
@Transactional
@WithMockUser(roles = "ADMIN")
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Ativação de conta do portal — painel, API e portal")
class AtivacaoPortalIntegrationTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private MockMvc mockMvc;
    private Cliente semSenha;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        // Cadastrado pela clínica: sem senha, não entra no portal
        semSenha = clienteRepository.save(Cliente.builder().nome("Maria Ativacao Souza").email("maria.ativ@teste.com")
                .telefone("98999995555").cpf("55544433322").build());
    }

    private String gerarLinkNoPainel(Long clienteId) throws Exception {
        Object link = mockMvc.perform(post("/web/clientes/" + clienteId + "/link-ativacao").with(csrf()))
                .andExpect(redirectedUrl("/web/clientes/" + clienteId))
                .andReturn().getFlashMap().get("linkAtivacao");
        assertThat(link).asString().startsWith("http://localhost/portal/ativar?token=");
        return (String) link;
    }

    private static String token(String link) {
        return UriComponentsBuilder.fromUriString(link).build().getQueryParams().getFirst("token");
    }

    private void loginNoPortal(String email, String senha, String mensagemEsperada, String chave) throws Exception {
        mockMvc.perform(post("/portal/login").with(csrf()).param("email", email).param("senha", senha))
                .andExpect(flash().attribute(chave, containsString(mensagemEsperada)));
    }

    @Test
    @DisplayName("painel gera o link, o cliente cria a senha, entra logado e depois faz login normalmente")
    void fluxoCompleto(CapturedOutput saida) throws Exception {
        mockMvc.perform(get("/web/clientes/" + semSenha.getId()))
                .andExpect(content().string(containsString("Sem acesso")))
                .andExpect(content().string(containsString("Gerar link de ativação")));
        loginNoPortal("maria.ativ@teste.com", "minhasenha", "inválidos", "mensagemErro");

        String link = gerarLinkNoPainel(semSenha.getId());
        String token = token(link);
        assertThat(saida.getAll()).as("o código nunca vai para o log").doesNotContain(token);
        assertThat(clienteRepository.findById(semSenha.getId()).orElseThrow().getTokenAtivacaoHash())
                .as("o banco guarda só o hash").isNotEqualTo(token).hasSize(64);

        mockMvc.perform(get("/web/clientes/" + semSenha.getId()))
                .andExpect(content().string(containsString("Link pendente até")))
                .andExpect(content().string(not(containsString(token))));

        mockMvc.perform(get("/portal/ativar").param("token", token))
                .andExpect(status().isOk())
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("Olá, <strong>Maria</strong>")));

        MockHttpSession sessao = new MockHttpSession();
        mockMvc.perform(post("/portal/ativar").session(sessao).with(csrf())
                        .param("token", token).param("senha", "minhasenha").param("confirmarSenha", "minhasenha"))
                .andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Senha criada")));
        assertThat(((Cliente) sessao.getAttribute("clienteLogado")).getId()).isEqualTo(semSenha.getId());

        Cliente ativado = clienteRepository.findById(semSenha.getId()).orElseThrow();
        assertThat(passwordEncoder.matches("minhasenha", ativado.getSenha())).isTrue();
        assertThat(ativado.getTokenAtivacaoHash()).isNull();
        loginNoPortal("maria.ativ@teste.com", "minhasenha", "Bem-vindo", "mensagemSucesso");

        // uso único: o mesmo link não serve de novo
        mockMvc.perform(get("/portal/ativar").param("token", token))
                .andExpect(content().string(containsString(AtivacaoPortalService.LINK_INVALIDO)))
                .andExpect(content().string(not(containsString("name=\"senha\""))));
        mockMvc.perform(post("/portal/ativar").with(csrf())
                        .param("token", token).param("senha", "outrasenha").param("confirmarSenha", "outrasenha"))
                .andExpect(content().string(containsString(AtivacaoPortalService.LINK_INVALIDO)));
        assertThat(passwordEncoder.matches("minhasenha",
                clienteRepository.findById(semSenha.getId()).orElseThrow().getSenha())).isTrue();

        mockMvc.perform(get("/web/clientes/" + semSenha.getId()))
                .andExpect(content().string(containsString("Ativo")))
                .andExpect(content().string(containsString("Gerar link para redefinir a senha")));
    }

    @Test
    @DisplayName("link novo anula o anterior; link vencido, inexistente ou ausente mostra a mensagem genérica")
    void linksInvalidos() throws Exception {
        String antigo = token(gerarLinkNoPainel(semSenha.getId()));
        String novo = token(gerarLinkNoPainel(semSenha.getId()));

        mockMvc.perform(get("/portal/ativar").param("token", antigo))
                .andExpect(content().string(containsString(AtivacaoPortalService.LINK_INVALIDO)));
        mockMvc.perform(get("/portal/ativar").param("token", novo))
                .andExpect(content().string(containsString("Criar senha e entrar")));

        Cliente c = clienteRepository.findById(semSenha.getId()).orElseThrow();
        c.setTokenAtivacaoExpiraEm(LocalDateTime.now().minusSeconds(1));
        clienteRepository.saveAndFlush(c);
        mockMvc.perform(get("/portal/ativar").param("token", novo))
                .andExpect(content().string(containsString(AtivacaoPortalService.LINK_INVALIDO)));

        mockMvc.perform(get("/portal/ativar").param("token", "nao-existe"))
                .andExpect(content().string(containsString(AtivacaoPortalService.LINK_INVALIDO)));
        mockMvc.perform(get("/portal/ativar"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(AtivacaoPortalService.LINK_INVALIDO)));
    }

    @Test
    @DisplayName("senha curta ou diferente volta ao formulário com o aviso e o link continua valendo")
    void senhaForaDasRegras() throws Exception {
        String token = token(gerarLinkNoPainel(semSenha.getId()));

        mockMvc.perform(post("/portal/ativar").with(csrf())
                        .param("token", token).param("senha", "123").param("confirmarSenha", "123"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("pelo menos 6")))
                .andExpect(content().string(containsString("value=\"" + token + "\"")));
        mockMvc.perform(post("/portal/ativar").with(csrf())
                        .param("token", token).param("senha", "1234567").param("confirmarSenha", "7654321"))
                .andExpect(content().string(containsString("não conferem")));
        mockMvc.perform(post("/portal/ativar")
                        .param("token", token).param("senha", "1234567").param("confirmarSenha", "1234567"))
                .andExpect(redirectedUrl("/portal?sessaoExpirada")); // sem token CSRF: recusado

        assertThat(clienteRepository.findById(semSenha.getId()).orElseThrow().getSenha()).isNull();
        mockMvc.perform(get("/portal/ativar").param("token", token))
                .andExpect(content().string(containsString("Criar senha e entrar")));
    }

    @Test
    @DisplayName("redefinição: quem esqueceu a senha recebe um link, e a senha antiga deixa de valer")
    void redefinirSenha() throws Exception {
        semSenha.setSenha(passwordEncoder.encode("senhaantiga"));
        clienteRepository.saveAndFlush(semSenha);

        mockMvc.perform(post("/web/clientes/" + semSenha.getId() + "/link-ativacao").with(csrf()))
                .andExpect(flash().attribute("mensagemSucesso", containsString("redefinir")));
        String token = token(gerarLinkNoPainel(semSenha.getId()));
        mockMvc.perform(post("/portal/ativar").with(csrf())
                        .param("token", token).param("senha", "senhanova").param("confirmarSenha", "senhanova"))
                .andExpect(redirectedUrl("/portal"));

        loginNoPortal("maria.ativ@teste.com", "senhaantiga", "inválidos", "mensagemErro");
        loginNoPortal("maria.ativ@teste.com", "senhanova", "Bem-vindo", "mensagemSucesso");
    }

    @Test
    @DisplayName("API: ADMIN gera o link (200); USER recebe 403; cliente inexistente → 404")
    void api() throws Exception {
        String corpo = mockMvc.perform(post("/api/v1/clientes/" + semSenha.getId() + "/link-ativacao"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.link").value(containsString("/portal/ativar?token=")))
                .andExpect(jsonPath("$.validoAte").exists())
                .andExpect(jsonPath("$.redefinicao").value(false))
                .andReturn().getResponse().getContentAsString();
        String token = token(new ObjectMapper().readTree(corpo).get("link").asText());
        mockMvc.perform(get("/portal/ativar").param("token", token))
                .andExpect(content().string(containsString("Criar senha e entrar")));

        mockMvc.perform(post("/api/v1/clientes/" + semSenha.getId() + "/link-ativacao")
                        .with(user("leitor").roles("USER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/clientes/999999/link-ativacao"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("painel: só ADMIN gera link; sem token CSRF é recusado")
    void painelProtegido() throws Exception {
        mockMvc.perform(post("/web/clientes/" + semSenha.getId() + "/link-ativacao").with(csrf())
                        .with(user("leitor").roles("USER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/web/clientes/" + semSenha.getId() + "/link-ativacao"))
                .andExpect(redirectedUrl("/web/login?expirada")); // sem token CSRF: recusado
        assertThat(clienteRepository.findById(semSenha.getId()).orElseThrow().getTokenAtivacaoHash()).isNull();
    }

    @Test
    @DisplayName("cadastro no portal com e-mail já cadastrado pela clínica orienta a pedir o link")
    void cadastroDuplicadoOrienta() throws Exception {
        mockMvc.perform(post("/portal/cadastro").with(cadastroAberto()).with(csrf())
                        .param("nome", "Maria").param("email", "maria.ativ@teste.com")
                        .param("telefone", "98999995555").param("cpf", "11122233344")
                        .param("senha", "123456").param("confirmarSenha", "123456"))
                .andExpect(content().string(containsString("link de ativação")));
        mockMvc.perform(get("/portal"))
                .andExpect(content().string(containsString("Peça à clínica o link de ativação")));
    }
}
