package com.example.pettracker.dto;

public record MapPoint(long id, long petId, double latitude, double longitude, Integer batteryPercent,
                       Double batteryVoltage, String petName, String timestamp) {}
