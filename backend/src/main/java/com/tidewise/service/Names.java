package com.tidewise.service;

public final class Names {
    private Names() {}

    public static String first(String full) {
        if (full == null || full.isBlank()) return "";
        String[] parts = full.trim().split("\\s+");
        // "Hajia Amina Iddrisu" -> "Amina": honorifics are not first names.
        if (parts.length > 1 && (parts[0].equalsIgnoreCase("hajia") || parts[0].equalsIgnoreCase("alhaji")
                || parts[0].equalsIgnoreCase("madam") || parts[0].equalsIgnoreCase("auntie")
                || parts[0].equalsIgnoreCase("mma") || parts[0].equalsIgnoreCase("maame"))) {
            return parts[1];
        }
        return parts[0];
    }
}
