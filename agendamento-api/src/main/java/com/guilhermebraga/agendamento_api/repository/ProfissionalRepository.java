package com.guilhermebraga.agendamento_api.repository;

import com.guilhermebraga.agendamento_api.entity.Profissional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repositório de acesso aos dados da entidade Profissional.
 * Métodos customizados gerados automaticamente pelo Spring Data JPA.
 *
 * @author Guilherme Braga
 */
@Repository
public interface ProfissionalRepository extends JpaRepository<Profissional, Long> {

    /**
     * Busca profissional pelo e-mail — verifica duplicidade no cadastro.
     */
    Optional<Profissional> findByEmail(String email);

    /**
     * Verifica se outro profissional já usa esse e-mail (usado no PUT).
     */
    boolean existsByEmailAndIdNot(String email, Long id);

    /**
     * Busca o profissional travando a linha até o fim da transação (SELECT ... FOR UPDATE).
     * Usado ao criar ou mover um agendamento: duas reservas simultâneas para o mesmo
     * profissional passam a ser feitas uma depois da outra, e a segunda enxerga o conflito.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Profissional p where p.id = :id")
    Optional<Profissional> findByIdComBloqueio(@Param("id") Long id);
}