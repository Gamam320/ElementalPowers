package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.util.Arrays;

public enum Element {
    FIRE("Fire", NamedTextColor.RED, "\u25B2", false, "Fire resistance + chance to ignite entities you hit"),
    WIND("Wind", NamedTextColor.AQUA, "\u2248", false, "No fall damage"),
    WATER("Water", NamedTextColor.BLUE, "\u25CF", false, "Dolphin's Grace"),
    EARTH("Earth", NamedTextColor.GREEN, "\u25C6", false, "+2 hearts (extra max health)"),
    DARK("Dark", NamedTextColor.DARK_PURPLE, "\u2726", false, "Clarity: immune to blindness and darkness"),
    LIGHT("Light", TextColor.color(0xFFE066), "\u2605", false, "Clarity: immune to blindness and darkness"),
    ACID("Acid", TextColor.color(0xA6FF00), "\u2666", false, "Immune to all negative potion effects"),
    ICE("Ice", TextColor.color(0xB8E6FF), "\u2744", false, "Shift + right-click boots to give them Frost Walker"),
    LIGHTNING("Lightning", NamedTextColor.YELLOW, "\u26A1", false, "Conductor: immune to lightning, permanent Speed I"),
    /** MYTHIC: never rolled or rerolled. Only obtained with a Gold Core that an operator gives out. */
    GOLD("Gold", NamedTextColor.GOLD, "\u2756", true, "Gilded Skin: extra absorption hearts that regenerate (up to 3)");

    private final String displayName;
    private final TextColor color;
    private final String glyph;
    private final boolean mythic;
    private final String passive;

    Element(String displayName, TextColor color, String glyph, boolean mythic, String passive) {
        this.displayName = displayName;
        this.color = color;
        this.glyph = glyph;
        this.mythic = mythic;
        this.passive = passive;
    }

    public String displayName() {
        return displayName;
    }

    public Component display() {
        return Component.text(displayName, color);
    }

    public TextColor color() {
        return color;
    }

    /** Symbol used for this element in the energy display. */
    public String glyph() {
        return glyph;
    }

    /** Mythic elements can't be rolled, rerolled or randomly given. */
    public boolean mythic() {
        return mythic;
    }

    public String passive() {
        return passive;
    }

    /** Every element that can come up in a roll (everything except mythic ones). */
    public static Element[] rollable() {
        return Arrays.stream(values()).filter(e -> !e.mythic).toArray(Element[]::new);
    }

    /** Accepts any element name, plus "air" for wind (any case). Returns null if unknown. */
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
