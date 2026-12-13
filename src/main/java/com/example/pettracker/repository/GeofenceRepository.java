package com.example.pettracker.repository;

import com.example.pettracker.entity.Geofence;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface GeofenceRepository extends JpaRepository<Geofence, Long> {

    Optional<Geofence> findByPetId(Long petId);

    List<Geofence> findAllByPetIdOrderByIdAsc(Long petId);

    List<Geofence> findAllByPetIdAndEnabledTrue(Long petId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Geofence> findByIdAndPetId(Long id, Long petId);

    long countByPetId(Long petId);

    void deleteByPetId(Long petId);
}
