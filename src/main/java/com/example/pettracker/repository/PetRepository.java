package com.example.pettracker.repository;

import com.example.pettracker.entity.Pet;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PetRepository extends JpaRepository<Pet, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Pet p where p.id = :id")
    Optional<Pet> findForWalkUpdate(@Param("id") Long id);

    @Query("SELECT p.id AS id, p.name AS name, p.terminalId AS terminalId FROM Pet p WHERE p.terminalId IS NOT NULL AND p.terminalId <> ''")
    List<TerminalPetLookup> findAllTerminalLookups();

    interface TerminalPetLookup {
        Long getId();
        String getName();
        String getTerminalId();
    }

    long countByOwnerId(Long ownerId);

    @Override
    @EntityGraph(attributePaths = "owner")
    List<Pet> findAll();

    @Override
    @EntityGraph(attributePaths = "owner")
    Page<Pet> findAll(Pageable pageable);

    @Override
    @EntityGraph(attributePaths = "owner")
    Optional<Pet> findById(Long id);

    @EntityGraph(attributePaths = "owner")
    List<Pet> findByOwnerId(Long ownerId);

    @EntityGraph(attributePaths = "owner")
    List<Pet> findByOwnerId(Long ownerId, Pageable pageable);

    @Query("""
            SELECT DISTINCT p
            FROM Pet p
            LEFT JOIN PetAccess access ON access.pet = p
            WHERE p.owner.id = :userId OR access.user.id = :userId
            """)
    @EntityGraph(attributePaths = "owner")
    List<Pet> findAccessibleForUser(@Param("userId") Long userId);

    @Query("""
            SELECT DISTINCT p
            FROM Pet p
            LEFT JOIN PetAccess access ON access.pet = p
            WHERE p.owner.id = :userId OR access.user.id = :userId
            """)
    @EntityGraph(attributePaths = "owner")
    List<Pet> findAccessibleForUser(@Param("userId") Long userId, Pageable pageable);

    @EntityGraph(attributePaths = "owner")
    Optional<Pet> findByOwnerIdAndNameIgnoreCase(Long ownerId, String name);

    @EntityGraph(attributePaths = "owner")
    Optional<Pet> findByImei(String imei);


    @EntityGraph(attributePaths = "owner")
    Optional<Pet> findByTerminalId(String terminalId);
}
