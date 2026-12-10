package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * /trust request <player>   ask someone to trust you
 * /trust accept <player>    accept their request
 * /trust deny <player>      turn it down
 * /trust remove <player>    stop trusting someone
 * /trust list               see who you trust
 *
 * Trusted players (always mutual) are completely ignored by each other's abilities and passives:
 * no damage, knockback, fire, freezing, pulling, nothing. Saved in plugins/ElementalPowers/trust.yml.
 */
public final class TrustManager {

    private static final long REQUEST_TTL_MS = 60_000L;

    private final JavaPlugin plugin;
    private final File file;
    /** player -> everyone they trust */
    private final Map<UUID, Set<UUID>> trusted = new HashMap<>();
    /** last known names, so offline players can still be listed / removed */
    private final Map<UUID, String> names = new HashMap<>();
    /** target -> (requester -> expiry time in ms) */
    private final Map<UUID, Map<UUID, Long>> pending = new HashMap<>();

    public TrustManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "trust.yml");
    }

    // ------------------------------------------------------------------ STORAGE

    public void load() {
        if (!file.exists()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);

        ConfigurationSection n = yml.getConfigurationSection("names");
        if (n != null) {
            for (String key : n.getKeys(false)) {
                try {
                    names.put(UUID.fromString(key), n.getString(key, "?"));
                } catch (IllegalArgumentException ignored) {
                    // skip a broken entry
                }
            }
        }
        ConfigurationSection t = yml.getConfigurationSection("trusted");
        if (t != null) {
            for (String key : t.getKeys(false)) {
                try {
                    UUID owner = UUID.fromString(key);
                    Set<UUID> set = new HashSet<>();
                    for (String s : t.getStringList(key)) {
                        try {
                            set.add(UUID.fromString(s));
                        } catch (IllegalArgumentException ignored) {
                            // skip a broken entry
                        }
                    }
                    trusted.put(owner, set);
                } catch (IllegalArgumentException ignored) {
                    // skip a broken entry
                }
            }
        }
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Map.Entry<UUID, String> e : names.entrySet()) {
            yml.set("names." + e.getKey(), e.getValue());
        }
        for (Map.Entry<UUID, Set<UUID>> e : trusted.entrySet()) {
            List<String> ids = new ArrayList<>();
            for (UUID u : e.getValue()) ids.add(u.toString());
            yml.set("trusted." + e.getKey(), ids);
        }
        try {
            plugin.getDataFolder().mkdirs();
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save trust.yml: " + ex.getMessage());
        }
    }

    public void rememberName(Player p) {
        String old = names.put(p.getUniqueId(), p.getName());
        if (!p.getName().equals(old) && trusted.containsKey(p.getUniqueId())) save();
    }

    // -------------------------------------------------------------------- QUERY

    public boolean areTrusted(UUID a, UUID b) {
        Set<UUID> set = trusted.get(a);
        return set != null && set.contains(b);
    }

    private String nameOf(UUID id) {
        String n = names.get(id);
        return n != null ? n : "unknown";
    }

    // ----------------------------------------------------------------- COMMANDS

    public void handle(Player p, String[] args) {
        purgeExpired();
        if (args.length == 0) {
            usage(p);
            return;
        }
        switch (args[0].toLowerCase()) {
            case "request", "add" -> request(p, args);
            case "accept" -> accept(p, args);
            case "deny", "decline" -> deny(p, args);
            case "remove", "untrust" -> remove(p, args);
            case "list" -> list(p);
            default -> usage(p);
        }
    }

    private void usage(Player p) {
        p.sendMessage(Component.text("Trust: abilities never affect people you trust.", NamedTextColor.GRAY));
        p.sendMessage(Component.text("/trust request <player>   /trust accept <player>   /trust deny <player>", NamedTextColor.GRAY));
        p.sendMessage(Component.text("/trust remove <player>   /trust list", NamedTextColor.GRAY));
    }

    private void request(Player p, String[] args) {
        if (args.length < 2) {
            p.sendMessage(Component.text("Usage: /trust request <player>", NamedTextColor.RED));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            p.sendMessage(Component.text(args[1] + " isn't online.", NamedTextColor.RED));
            return;
        }
        if (target.equals(p)) {
            p.sendMessage(Component.text("You can't trust yourself (you already do).", NamedTextColor.RED));
            return;
        }
        if (areTrusted(p.getUniqueId(), target.getUniqueId())) {
            p.sendMessage(Component.text("You already trust " + target.getName() + ".", NamedTextColor.YELLOW));
            return;
        }

        names.put(p.getUniqueId(), p.getName());
        names.put(target.getUniqueId(), target.getName());
        pending.computeIfAbsent(target.getUniqueId(), k -> new HashMap<>())
                .put(p.getUniqueId(), System.currentTimeMillis() + REQUEST_TTL_MS);

        p.sendMessage(Component.text("Trust request sent to " + target.getName() + ". It expires in 60 seconds.", NamedTextColor.GRAY));
        target.sendMessage(Component.text(p.getName(), NamedTextColor.AQUA)
                .append(Component.text(" wants to trust you, so your abilities won't affect each other. ", NamedTextColor.GRAY))
                .append(Component.text("[Accept]", NamedTextColor.GREEN)
                        .clickEvent(ClickEvent.runCommand("/trust accept " + p.getName())))
                .append(Component.text(" "))
                .append(Component.text("[Deny]", NamedTextColor.RED)
                        .clickEvent(ClickEvent.runCommand("/trust deny " + p.getName()))));
    }

    private void accept(Player p, String[] args) {
        UUID requester = findRequest(p, args.length >= 2 ? args[1] : null);
        if (requester == null) return;

        trusted.computeIfAbsent(p.getUniqueId(), k -> new HashSet<>()).add(requester);
        trusted.computeIfAbsent(requester, k -> new HashSet<>()).add(p.getUniqueId());
        clearRequest(p.getUniqueId(), requester);
        clearRequest(requester, p.getUniqueId());
        save();

        p.sendMessage(Component.text("You and " + nameOf(requester) + " now trust each other.", NamedTextColor.GREEN));
        Player other = Bukkit.getPlayer(requester);
        if (other != null) {
            other.sendMessage(Component.text(p.getName() + " accepted your trust request. You now trust each other.", NamedTextColor.GREEN));
        }
    }

    private void deny(Player p, String[] args) {
        UUID requester = findRequest(p, args.length >= 2 ? args[1] : null);
        if (requester == null) return;

        clearRequest(p.getUniqueId(), requester);
        p.sendMessage(Component.text("Denied " + nameOf(requester) + "'s trust request.", NamedTextColor.GRAY));
        Player other = Bukkit.getPlayer(requester);
        if (other != null) {
            other.sendMessage(Component.text(p.getName() + " denied your trust request.", NamedTextColor.RED));
        }
    }

    private void remove(Player p, String[] args) {
        if (args.length < 2) {
            p.sendMessage(Component.text("Usage: /trust remove <player>", NamedTextColor.RED));
            return;
        }
        Set<UUID> mine = trusted.get(p.getUniqueId());
        UUID found = null;
        if (mine != null) {
            for (UUID u : mine) {
                if (nameOf(u).equalsIgnoreCase(args[1])) {
                    found = u;
                    break;
                }
            }
        }
        if (found == null) {
            p.sendMessage(Component.text("You don't trust anyone called " + args[1] + ".", NamedTextColor.RED));
            return;
        }

        mine.remove(found);
        Set<UUID> theirs = trusted.get(found);
        if (theirs != null) theirs.remove(p.getUniqueId());
        save();

        p.sendMessage(Component.text("You no longer trust " + nameOf(found) + ".", NamedTextColor.GRAY));
        Player other = Bukkit.getPlayer(found);
        if (other != null) {
            other.sendMessage(Component.text(p.getName() + " removed your trust.", NamedTextColor.GRAY));
        }
    }

    private void list(Player p) {
        Set<UUID> mine = trusted.get(p.getUniqueId());
        if (mine == null || mine.isEmpty()) {
            p.sendMessage(Component.text("You don't trust anyone yet. Use /trust request <player>.", NamedTextColor.GRAY));
            return;
        }
        p.sendMessage(Component.text("You trust:", NamedTextColor.GRAY));
        for (UUID u : mine) {
            boolean online = Bukkit.getPlayer(u) != null;
            p.sendMessage(Component.text(" - " + nameOf(u) + (online ? " (online)" : ""),
                    online ? NamedTextColor.GREEN : NamedTextColor.DARK_GRAY));
        }
    }

    // ------------------------------------------------------------------ HELPERS

    /** Finds a pending request sent to p. With no name given it works if there's exactly one. */
    private UUID findRequest(Player p, String name) {
        Map<UUID, Long> mine = pending.get(p.getUniqueId());
        if (mine == null || mine.isEmpty()) {
            p.sendMessage(Component.text("You have no pending trust requests.", NamedTextColor.RED));
            return null;
        }
        if (name == null) {
            if (mine.size() == 1) return mine.keySet().iterator().next();
            p.sendMessage(Component.text("You have several requests. Say which one: /trust accept <player>", NamedTextColor.RED));
            return null;
        }
        for (UUID u : mine.keySet()) {
            if (nameOf(u).equalsIgnoreCase(name)) return u;
        }
        p.sendMessage(Component.text("No pending request from " + name + ".", NamedTextColor.RED));
        return null;
    }

    private void clearRequest(UUID target, UUID requester) {
        Map<UUID, Long> m = pending.get(target);
        if (m != null) {
            m.remove(requester);
            if (m.isEmpty()) pending.remove(target);
        }
    }

    private void purgeExpired() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Map<UUID, Long>>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            Map<UUID, Long> m = it.next().getValue();
            m.values().removeIf(expiry -> expiry < now);
            if (m.isEmpty()) it.remove();
        }
    }

    // --------------------------------------------------------------- TAB COMPLETE

    public List<String> tab(Player p, String[] args) {
        purgeExpired();
        if (args.length == 1) {
            return filter(List.of("request", "accept", "deny", "remove", "list"), args[0]);
        }
        if (args.length == 2) {
            List<String> out = new ArrayList<>();
            switch (args[0].toLowerCase()) {
                case "request", "add" -> {
                    for (Player o : Bukkit.getOnlinePlayers()) {
                        if (!o.equals(p) && !areTrusted(p.getUniqueId(), o.getUniqueId())) out.add(o.getName());
                    }
                }
                case "accept", "deny", "decline" -> {
                    Map<UUID, Long> mine = pending.get(p.getUniqueId());
                    if (mine != null) for (UUID u : mine.keySet()) out.add(nameOf(u));
                }
                case "remove", "untrust" -> {
                    Set<UUID> mine = trusted.get(p.getUniqueId());
                    if (mine != null) for (UUID u : mine) out.add(nameOf(u));
                }
                default -> { }
            }
            return filter(out, args[1]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase();
        List<String> out = new ArrayList<>();
        for (String s : options) if (s.toLowerCase().startsWith(lower)) out.add(s);
        return out;
    }
}
