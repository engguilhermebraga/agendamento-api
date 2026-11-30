package com.guilhermebraga.agendamento_api.controller.web;

import com.guilhermebraga.agendamento_api.security.LimiteLoginPainelFilter;
import com.guilhermebraga.agendamento_api.security.UsuariosIniciais;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@RequiredArgsConstructor
public class LoginWebController {

    private final UsuariosIniciais usuariosIniciais;

    @GetMapping("/web/login")
    public String loginPage(HttpServletRequest request, Model model) {
        // Aviso de muitas tentativas, quando o LimiteLoginPainelFilter mostra esta tela com 429
        Object bloqueio = request.getAttribute(LimiteLoginPainelFilter.ATRIBUTO_MENSAGEM);
        if (bloqueio != null) {
            model.addAttribute("mensagemBloqueio", bloqueio);
        }
        // Vazio em produção: a tela só mostra as credenciais de demonstração em dev/test
        model.addAttribute("credenciaisDemonstracao", usuariosIniciais.getCredenciaisDemonstracao());
        return "web/login";
    }
}
