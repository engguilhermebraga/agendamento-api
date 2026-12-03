package com.guilhermebraga.agendamento_api.security;

/**
 * Máscaras para escrever dados pessoais no log sem o valor completo (LGPD).
 * <p>
 * O log continua útil para entender o que aconteceu (qual cadastro conflitou, de que domínio veio o
 * e-mail), mas quem lê o arquivo de log não consegue reconstruir o CPF ou o e-mail de ninguém.
 * Quando o registro já tem id, prefira logar só o id.
 * <p>
 * Caracteres de controle (quebra de linha, tab) viram {@code ?}: um valor digitado não consegue
 * forjar uma linha falsa no log.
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

    private static String semControle(String texto) {
        return texto.replaceAll("\\p{Cntrl}", "?");
    }
}
