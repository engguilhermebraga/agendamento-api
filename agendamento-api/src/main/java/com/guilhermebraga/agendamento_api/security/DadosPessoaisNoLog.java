package com.guilhermebraga.agendamento_api.security;

/**
 * Máscaras para escrever dados pessoais no log sem o valor completo (LGPD).
 * <p>
 * O log continua útil para entender o que aconteceu (qual cadastro conflitou, de que domínio veio o
 * e-mail), sem o CPF nem o e-mail completos. O domínio do e-mail aparece inteiro: num domínio
 * pessoal ou de uma empresa pequena, ele ainda pode apontar quem é a pessoa. Quando o registro já
 * tem id, prefira logar só o id.
 * <p>
 * Caracteres de controle, separadores de linha do Unicode e caracteres invisíveis de formatação
 * (quebra de linha, tab, U+2028, inversão de direção do texto) viram {@code ?}: um valor digitado
 * não consegue forjar uma linha falsa no log nem disfarçar o texto.
 */
public final class DadosPessoaisNoLog {

    /** O que aparece no lugar de um valor vazio ou curto demais para mascarar. */
    static final String OCULTO = "***";

    private DadosPessoaisNoLog() {
    }

    /** CPF com só os 2 últimos dígitos: {@code 12345678900} vira {@code *********00}. */
    public static String cpf(String cpf) {
        if (cpf == null || cpf.length() <= 2) {
            return OCULTO;
        }
        return semControle("*".repeat(cpf.length() - 2) + cpf.substring(cpf.length() - 2));
    }

    /**
     * E-mail com a primeira letra e o domínio: {@code maria.silva@teste.com} vira {@code m***@teste.com}.
     * Com uma letra só antes do {@code @}, nem ela aparece ({@code a@teste.com} vira {@code ***@teste.com}).
     */
    public static String email(String email) {
        if (email == null) {
            return OCULTO;
        }
        int arroba = email.lastIndexOf('@');
        if (arroba < 0) {
            return OCULTO;
        }
        int fimDaPrimeiraLetra = email.offsetByCodePoints(0, 1);
        String inicio = arroba > fimDaPrimeiraLetra ? email.substring(0, fimDaPrimeiraLetra) : "";
        return semControle(inicio + OCULTO + email.substring(arroba));
    }

    /**
     * Texto livre com os caracteres de controle e invisíveis trocados por {@code ?} (ver acima), para
     * um valor não forjar uma linha falsa no log. Não mascara: use só com o que não é dado pessoal.
     */
    public static String semControle(String texto) {
        return texto.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", "?");
    }
}
