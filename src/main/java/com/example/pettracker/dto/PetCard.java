package com.example.pettracker.dto;

public record PetCard(long id, String name, String type, String race, String status,
                      String statusLabel, String neighborhood) {}
