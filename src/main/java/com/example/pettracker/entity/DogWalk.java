package com.example.pettracker.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "dog_walks")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DogWalk {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "walk_request_id", unique = true)
    private WalkRequest walkRequest;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "walker_profile_id")
    private DogWalkerProfile walkerProfile;

    // Set for walks started directly by an owner or temporary caregiver.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "started_by_id")
    private User startedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pet_id")
    private Pet pet;

    @Column(precision = 10, scale = 2)
    private BigDecimal agreedPrice;

    private Instant startedAt;

    // Paused bookings still reserve the pet and retain their IN_PROGRESS lifecycle.
    private Instant pausedAt;

    private Instant completedAt;

    @Enumerated(EnumType.STRING)
    private Status status;

    public enum Status {
        IN_PROGRESS,
        COMPLETED,
        CANCELLED
    }
}
