package org.rescue;

import java.time.Instant;

public record Listing(
        long id,
        String title,
        String donor,
        String category,
        int totalPortions,
        int availablePortions,
        String storage,
        String allergens,
        Instant listedAt,
        Instant expiresAt,
        boolean reserved, String address) {}
