package com.abdimaalik.portfolio.service;

public class AssetAlreadyExistsException extends RuntimeException {

    AssetAlreadyExistsException(String name) {
        super("Asset already exists: " + name);
    }
}
