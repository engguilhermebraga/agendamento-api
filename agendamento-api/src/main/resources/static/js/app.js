/*
 * Comportamentos das telas do painel, do portal e das páginas de erro.
 *
 * A Content-Security-Policy (script-src 'self') só deixa rodar arquivos servidos pelo app:
 * nenhum template pode ter <script> embutido, atributo de evento (onclick, onsubmit...) nem
 * link "javascript:". Por isso todo o código fica aqui, e cada template liga o que precisa
 * com atributos data-*:
 *
 *   <form data-confirmar="texto">              pergunta antes de enviar (Cancelar não envia)
 *   <input data-filtro-tabela="idDaTabela"
 *          data-sem-resultado="idDoAviso">     filtra as linhas da tabela pelo texto digitado
 *   <select data-info-servico="idDoQuadro">    mostra duração e preço do serviço escolhido
 *                                              (opções com data-duracao e data-preco; no quadro,
 *                                              [data-mostra="duracao"] e [data-mostra="preco"])
 *   <select data-aviso="idDoAviso"
 *           data-aviso-valor="VALOR">          mostra o aviso quando o valor é escolhido
 *   <input data-confere-com="idDaSenha"
 *          data-aviso-diferente="idDoAviso">   bloqueia o envio se a confirmação não bate
 *   <button data-mostrar-senha="idDoCampo">    mostra e oculta a senha
 *   <button data-copiar="idDoCampo">           copia o valor do campo
 *   <div data-menu-ativo>                      destaca o link do menu da página atual
 *   <a data-voltar>                            volta para a página anterior
 *   <a data-recarregar>                        recarrega a página
 */
(function () {
    'use strict';

    function porId(id) {
        return id ? document.getElementById(id) : null;
    }

    function todos(seletor, dentroDe) {
        return Array.prototype.slice.call((dentroDe || document).querySelectorAll(seletor));
    }

    /* Destaca o link do menu cuja URL é o início do caminho atual */
    function menuAtivo() {
        var caminho = window.location.pathname;
        todos('[data-menu-ativo] .nav-link').forEach(function (link) {
            var href = link.getAttribute('href') || '';
            if (href && href !== '/' && caminho.startsWith(href)) {
                link.classList.add('active');
            }
        });
    }

    /* Antes de enviar: confirmação do formulário e conferência da senha */
    function aoEnviarFormulario(evento) {
        var form = evento.target;
        if (!(form instanceof HTMLFormElement)) {
            return;
        }

        var senhasConferem = true;
        todos('[data-confere-com]', form).forEach(function (confirmacao) {
            var senha = porId(confirmacao.getAttribute('data-confere-com'));
            var aviso = porId(confirmacao.getAttribute('data-aviso-diferente'));
            var igual = !senha || senha.value === confirmacao.value;
            if (aviso) {
                aviso.style.display = igual ? 'none' : 'block';
            }
            senhasConferem = senhasConferem && igual;
        });
        if (!senhasConferem) {
            evento.preventDefault();
            return;
        }

        var pergunta = form.getAttribute('data-confirmar');
        if (pergunta && !window.confirm(pergunta)) {
            evento.preventDefault();
        }
    }

    /* Filtro das listagens: esconde as linhas que não contêm o texto digitado */
    function filtroDeTabela(campo) {
        var tabela = porId(campo.getAttribute('data-filtro-tabela'));
        var semResultado = porId(campo.getAttribute('data-sem-resultado'));
        if (!tabela) {
            return;
        }
        campo.addEventListener('input', function () {
            var termo = campo.value.trim().toLowerCase();
            var visiveis = 0;
            // A linha de "nenhum cadastro" (#emptyRow) não entra no filtro
            todos('tbody tr:not(#emptyRow)', tabela).forEach(function (linha) {
                var bate = linha.textContent.toLowerCase().includes(termo);
                linha.style.display = bate ? '' : 'none';
                if (bate) {
                    visiveis++;
                }
            });
            if (semResultado) {
                semResultado.classList.toggle('d-none', termo === '' || visiveis > 0);
            }
        });
    }

    /* Duração e preço do serviço escolhido no formulário de agendamento */
    function infoDoServico(select) {
        var quadro = porId(select.getAttribute('data-info-servico'));
        if (!quadro) {
            return;
        }
        var duracao = quadro.querySelector('[data-mostra="duracao"]');
        var preco = quadro.querySelector('[data-mostra="preco"]');

        function atualizar() {
            var opcao = select.options[select.selectedIndex];
            if (opcao && opcao.value) {
                duracao.textContent = opcao.getAttribute('data-duracao');
                preco.textContent = parseFloat(opcao.getAttribute('data-preco')).toFixed(2).replace('.', ',');
                quadro.classList.remove('d-none');
            } else {
                quadro.classList.add('d-none');
            }
        }

        select.addEventListener('change', atualizar);
        // Ao voltar com erro de validação, o serviço já vem escolhido
        if (select.value) {
            atualizar();
        }
    }

    /* Aviso que aparece quando um valor específico é escolhido (ex.: status CANCELADO) */
    function avisoPorValor(select) {
        var aviso = porId(select.getAttribute('data-aviso'));
        var valor = select.getAttribute('data-aviso-valor');
        if (!aviso) {
            return;
        }
        select.addEventListener('change', function () {
            aviso.classList.toggle('d-none', select.value !== valor);
        });
    }

    /* Botão de olho: mostra e oculta a senha */
    function mostrarSenha(botao) {
        var campo = porId(botao.getAttribute('data-mostrar-senha'));
        var icone = botao.querySelector('i');
        if (!campo) {
            return;
        }
        botao.addEventListener('click', function () {
            var oculta = campo.type === 'password';
            campo.type = oculta ? 'text' : 'password';
            if (icone) {
                icone.className = oculta ? 'bi bi-eye-slash' : 'bi bi-eye';
            }
        });
    }

    /* Copia o valor de um campo (ex.: link de ativação). O ícone de "copiado" só aparece se a cópia deu certo. */
    function copiar(botao) {
        var campo = porId(botao.getAttribute('data-copiar'));
        if (!campo) {
            return;
        }
        var icone = botao.querySelector('i');

        function marcarCopiado() {
            if (icone) {
                icone.className = 'bi bi-clipboard-check';
            }
        }

        function copiarPeloCampo() {
            // Jeito antigo: copia o texto selecionado no campo
            campo.select();
            try {
                if (document.execCommand('copy')) {
                    marcarCopiado();
                }
            } catch (e) {
                // Sem cópia: o ícone continua o de copiar, e o link segue selecionado para Ctrl+C
            }
        }

        botao.addEventListener('click', function () {
            campo.select();
            if (navigator.clipboard && navigator.clipboard.writeText) {
                navigator.clipboard.writeText(campo.value).then(marcarCopiado, copiarPeloCampo);
            } else {
                copiarPeloCampo();
            }
        });
    }

    /* Links das páginas de erro: voltar e tentar de novo */
    function aoClicar(evento) {
        var link = evento.target instanceof Element ? evento.target.closest('a') : null;
        if (!link) {
            return;
        }
        if (link.hasAttribute('data-voltar')) {
            evento.preventDefault();
            window.history.back();
        } else if (link.hasAttribute('data-recarregar')) {
            evento.preventDefault();
            window.location.reload();
        }
    }

    function iniciar() {
        menuAtivo();
        todos('[data-filtro-tabela]').forEach(filtroDeTabela);
        todos('select[data-info-servico]').forEach(infoDoServico);
        todos('select[data-aviso]').forEach(avisoPorValor);
        todos('[data-mostrar-senha]').forEach(mostrarSenha);
        todos('[data-copiar]').forEach(copiar);
        document.addEventListener('submit', aoEnviarFormulario);
        document.addEventListener('click', aoClicar);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', iniciar);
    } else {
        iniciar();
    }
})();
