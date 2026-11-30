package com.guilhermebraga.agendamento_api.repository;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repositório de acesso aos dados da entidade Cliente.
 * Métodos customizados gerados automaticamente pelo Spring Data JPA.
 *
 * @author Guilherme Braga
 */
@Repository
public interface ClienteRepository extends JpaRepository<Cliente, Long> {

    /**
     * Busca cliente pelo e-mail — verifica duplicidade no cadastro.
     */
    Optional<Cliente> findByEmail(String email);

    /**
     * Busca cliente pelo CPF — verifica duplicidade no cadastro.
     */
    Optional<Cliente> findByCpf(String cpf);

    /**
     * Verifica se outro cliente já usa esse e-mail (ignora o próprio ID).
     */
    boolean existsByEmailAndIdNot(String email, Long id);

    /**
     * Verifica se outro cliente já usa esse CPF (ignora o próprio ID).
     */
    boolean existsByCpfAndIdNot(String cpf, Long id);

    /**
     * Cliente dono do link de ativação (pelo hash do código), com a linha travada até o fim da
     * transação: dois envios do mesmo link ao mesmo tempo não usam o código duas vezes.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Cliente> findByTokenAtivacaoHash(String tokenAtivacaoHash);

    /**
     * Mesma busca, sem travar: para só mostrar a página do link (abrir o link, ou a prévia que o
     * WhatsApp gera, não pode segurar a linha do cliente).
     */
    Optional<Cliente> readByTokenAtivacaoHash(String tokenAtivacaoHash);
}
