package com.abdimaalik.portfolio.model;

public final class Asset {
    private final String name;
    private final double value;
    private final double risk; // risk factor between 0 and 1

    public Asset(String name, double value, double risk) {
        if (value < 0){
            throw new IllegalArgumentException("Asset value cannot be negative.");
        }
        if (risk < 0 || risk > 1) {
            throw new IllegalArgumentException("Risk must be between 0 and 1.");
        }
        this.name = name;
        this.value = value;
        this.risk = risk;
    }

    public String getName() {
        return name;
    }

    public double getValue() {
        return value;
    }

    public double getRisk() {
        return risk;
    }

    @Override
    public String toString() {
        return name + " | Value: " + value + " | Risk: " + risk;
    }
}
