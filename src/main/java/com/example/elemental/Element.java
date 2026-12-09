package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

public enum Element {
    FIRE("Fire", NamedTextColor.RED, "Fire resistance + chance to ignite entities you hit"),
    WIND("Wind", NamedTextColor.AQUA, "No fall damage"),
    WATER("Water", NamedTextColor.BLUE, "Dolphin's Grace"),
    EARTH("Earth", NamedTextColor.GREEN, "+2 hearts (extra max health)");

    private final String displayName;
    private final NamedTextColor color;
    private final String passive;

    Element(String displayName, NamedTextColor color, String passive) {
        this.displayName = displayName;
        this.color = color;
        this.passive = passive;
    }

    public Component display() {
        return Component.text(displayName, color);
    }

    public NamedTextColor color() {
        return color;
    }

    public String passive() {
        return passive;
    }

    /** Accepts fire / wind / air / water / earth (any case). Returns null if unknown. */
    public static Element fromString(String s) {
        if (s == null) return null;
        s = s.toLowerCase();
        if (s.equals("air")) return WIND;
        for (Element e : values()) {
            if (e.name().equalsIgnoreCase(s)) return e;
        }
        return null;
    }
}
