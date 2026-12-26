package com.example.pettracker.dto;

public record DashboardPet(long id, String name, String type, String race, String status,
                           Integer age, Double weight, String ownerName, boolean canManage,
                           String city, String neighborhood, String imageUrl) {}
