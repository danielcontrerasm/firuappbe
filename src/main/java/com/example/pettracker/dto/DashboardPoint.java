package com.example.pettracker.dto;

public record DashboardPoint(long id, long petId, double latitude, double longitude,
                             Integer batteryPercent, Double batteryVoltage, String petName,
                             String timestamp, String address, String city, String neighborhood) {}
