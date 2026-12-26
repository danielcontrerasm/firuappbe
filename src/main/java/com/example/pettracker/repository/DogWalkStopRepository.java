package com.example.pettracker.repository;

import com.example.pettracker.entity.DogWalkStop;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DogWalkStopRepository extends JpaRepository<DogWalkStop, Long> {
    Optional<DogWalkStop> findByDogWalkIdAndClientRequestId(Long dogWalkId, String clientRequestId);

    List<DogWalkStop> findByDogWalkIdOrderByIdAsc(Long dogWalkId);
}
