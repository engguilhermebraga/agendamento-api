package com.guilhermebraga.agendamento_api.controller.web;

import com.guilhermebraga.agendamento_api.security.UsuariosIniciais;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@RequiredArgsConstructor
public class LoginWebController {

    private final UsuariosIniciais usuariosIniciais;

    @GetMapping("/web/login")
    public String loginPage(Model model) {
        // Vazio em produção: a tela só mostra as credenciais de demonstração em dev/test
        model.addAttribute("credenciaisDemonstracao", usuariosIniciais.getCredenciaisDemonstracao());
        return "web/login";
    }
}
