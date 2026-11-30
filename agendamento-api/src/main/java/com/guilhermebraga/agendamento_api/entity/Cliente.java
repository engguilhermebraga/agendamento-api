package com.guilhermebraga.agendamento_api.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;

/**
 * Entidade que representa um Cliente no sistema.
 * Mapeada para a tabela "clientes" no banco de dados.
 *
 * <p>{@code @DynamicUpdate}: o UPDATE grava só as colunas alteradas. Sem ele, uma requisição que
 * carregou o cliente antes de outra gravar (ex.: a clínica gera um link enquanto o cliente cria a
 * senha) devolveria os valores antigos de todas as colunas e apagaria a senha nova.
 *
 * @author Guilherme Braga
 */
@Entity
@DynamicUpdate
@Table(name = "clientes")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Cliente {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Nome completo do cliente.
     */
    @Column(name = "nome", nullable = false, length = 100)
    private String nome;

    /**
     * E-mail único do cliente.
     */
    @Column(name = "email", nullable = false, unique = true, length = 150)
    private String email;

    /**
     * Telefone para contato.
     */
    @Column(name = "telefone", nullable = false, length = 20)
    private String telefone;

    /**
     * CPF do cliente — somente números, único no sistema.
     */
    @Column(name = "cpf", nullable = false, unique = true, length = 11)
    private String cpf;

    /**
     * Senha hasheada com BCrypt — nullable para compatibilidade com clientes legados.
     */
    @Column(name = "senha", length = 255)
    private String senha;

    /**
     * Hash SHA-256 (hex) do código do link de ativação do portal. Nulo quando não há link pendente.
     * O código em si nunca é gravado.
     */
    @Column(name = "token_ativacao_hash", length = 64, unique = true)
    private String tokenAtivacaoHash;

    /**
     * Até quando o link de ativação vale.
     */
    @Column(name = "token_ativacao_expira_em")
    private LocalDateTime tokenAtivacaoExpiraEm;

    /**
     * Data e hora de criação do registro.
     */
    @Column(name = "criado_em", nullable = false, updatable = false)
    private LocalDateTime criadoEm;

    /**
     * Data e hora da última atualização.
     */
    @Column(name = "atualizado_em")
    private LocalDateTime atualizadoEm;

    /**
     * Preenchido automaticamente antes do INSERT.
     */
    @PrePersist
    public void prePersist() {
        this.criadoEm = LocalDateTime.now();
        this.atualizadoEm = LocalDateTime.now();
    }

    /**
     * Atualizado automaticamente antes do UPDATE.
     */
    @PreUpdate
    public void preUpdate() {
        this.atualizadoEm = LocalDateTime.now();
    }
}