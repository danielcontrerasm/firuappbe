package com.example.pettracker.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "dog_walk_stops", uniqueConstraints = @UniqueConstraint(columnNames = {"dog_walk_id", "client_request_id"}))
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DogWalkStop {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "dog_walk_id", nullable = false)
    private DogWalk dogWalk;

    @Column(name = "client_request_id", length = 64)
    private String clientRequestId;

    @Column(nullable = false, length = 1000)
    private String note;

    private Double latitude;
    private Double longitude;

    @Column(nullable = false)
    private Instant recordedAt;
}
