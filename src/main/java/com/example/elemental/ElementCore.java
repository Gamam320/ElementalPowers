package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/**
 * The Elemental Core: an expensive craftable item. Right-click it to reroll your element
 * (you always land on a different element than the one you have).
 *
 * Recipe (shaped):
 *   Diamond Block   Netherite Ingot   Diamond Block
 *   Heart of Sea    Nether Star       Totem of Undying
 *   Diamond Block   Netherite Ingot   Diamond Block
 */
public final class ElementCore {

    private final JavaPlugin plugin;
    private final NamespacedKey itemKey;
    private final NamespacedKey recipeKey;

    public ElementCore(JavaPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "element_core");
        this.recipeKey = new NamespacedKey(plugin, "element_core_recipe");
    }

    public NamespacedKey recipeKey() {
        return recipeKey;
    }

    public ItemStack create(int amount) {
        ItemStack item = new ItemStack(Material.ECHO_SHARD, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Elemental Core", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Right-click to reroll your element.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("You always get a different one.", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Fire ", NamedTextColor.RED)
                        .append(Component.text("Wind ", NamedTextColor.AQUA))
                        .append(Component.text("Water ", NamedTextColor.BLUE))
                        .append(Component.text("Earth", NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isCore(ItemStack item) {
        return item != null
                && item.getType() == Material.ECHO_SHARD
                && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    public void registerRecipe() {
        plugin.getServer().removeRecipe(recipeKey); // safe on /reload
        ShapedRecipe r = new ShapedRecipe(recipeKey, create(1));
        r.shape("DND", "HST", "DND");
        r.setIngredient('D', Material.DIAMOND_BLOCK);
        r.setIngredient('N', Material.NETHERITE_INGOT);
        r.setIngredient('H', Material.HEART_OF_THE_SEA);
        r.setIngredient('S', Material.NETHER_STAR);
        r.setIngredient('T', Material.TOTEM_OF_UNDYING);
        plugin.getServer().addRecipe(r);
    }
}
