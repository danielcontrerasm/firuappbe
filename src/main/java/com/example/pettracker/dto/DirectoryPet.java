package com.example.pettracker.dto;

import java.time.Instant;

public record DirectoryPet(long id, String name, String type, String race, String status,
                           Integer age, Double weight, String ownerName, boolean canManage,
                           Instant createdAt, String imageUrl) {}
