package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class ElementalPowers extends JavaPlugin implements Listener, TabExecutor {

    private NamespacedKey elementKey;
    private NamespacedKey healthKey;
    private Abilities abilities;
    private ElementCore core;

    /** player -> (ability name -> time in ms when it's ready again) */
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    /** stops a single right-click from using two Cores */
    private final Map<UUID, Long> lastReroll = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        elementKey = new NamespacedKey(this, "element");
        healthKey = new NamespacedKey(this, "earth_health");
        abilities = new Abilities(this);
        core = new ElementCore(this);
        core.registerRecipe();

        getServer().getPluginManager().registerEvents(this, this);
        for (String name : List.of("element", "ability", "ability1", "ability2", "ability3")) {
            var cmd = getCommand(name);
            if (cmd != null) {
                cmd.setExecutor(this);
                cmd.setTabCompleter(this);
            }
        }

        // Re-apply passives every 5s (covers milk buckets, death, effect clearing, etc.)
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) applyPassives(p);
        }, 20L, 100L);

        // Element aura: ALWAYS on for everyone with an element, except while invisible.
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) {
                Element e = getElement(p);
                if (e != null) abilities.aura(p, e);
            }
        }, 20L, 2L);
    }

    // ------------------------------------------------------------ ELEMENT DATA

    public Element getElement(Player p) {
        String s = p.getPersistentDataContainer().get(elementKey, PersistentDataType.STRING);
        return s == null ? null : Element.fromString(s);
    }

    public void setElement(Player p, Element e) {
        clearPassives(p);
        if (e == null) {
            p.getPersistentDataContainer().remove(elementKey);
        } else {
            p.getPersistentDataContainer().set(elementKey, PersistentDataType.STRING, e.name());
        }
        applyPassives(p);
    }

    /** Random element, never the one passed in (pass null for "any"). */
    private Element randomElement(Element exclude) {
        List<Element> pool = new ArrayList<>(List.of(Element.values()));
        if (exclude != null) pool.remove(exclude);
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    private void announce(Player p, Element e) {
        p.showTitle(Title.title(e.display().decorate(TextDecoration.BOLD),
                Component.text(e.passive(), NamedTextColor.GRAY)));
        p.sendMessage(Component.text("Your element is ", NamedTextColor.GRAY).append(e.display())
                .append(Component.text(". Passive: " + e.passive(), NamedTextColor.GRAY)));
        p.sendMessage(Component.text("Abilities: /a1 /a2 /a3 (or F / Shift+F). /ability lists them.", NamedTextColor.GRAY));
        abilities.burst(p, e);
    }

    // ----------------------------------------------------------------- PASSIVES
    // Wind (no fall damage) and Fire (ignite chance) are handled in the event listeners below.

    private void applyPassives(Player p) {
        Element e = getElement(p);
        if (e == null) return;
        switch (e) {
            case FIRE -> giveInfinite(p, PotionEffectType.FIRE_RESISTANCE);
            case WATER -> giveInfinite(p, PotionEffectType.DOLPHINS_GRACE);
            case EARTH -> addBonusHearts(p);
            default -> { }
        }
    }

    private void clearPassives(Player p) {
        for (PotionEffectType t : List.of(PotionEffectType.FIRE_RESISTANCE, PotionEffectType.DOLPHINS_GRACE)) {
            PotionEffect cur = p.getPotionEffect(t);
            if (cur != null && cur.isInfinite()) p.removePotionEffect(t);
        }
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp != null && hp.getModifier(healthKey) != null) hp.removeModifier(healthKey);
    }

    private void giveInfinite(Player p, PotionEffectType type) {
        PotionEffect cur = p.getPotionEffect(type);
        if (cur == null || !cur.isInfinite()) {
            p.addPotionEffect(new PotionEffect(type, PotionEffect.INFINITE_DURATION, 0, true, false, true));
        }
    }

    private void addBonusHearts(Player p) {
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp == null || hp.getModifier(healthKey) != null) return;
        hp.addModifier(new AttributeModifier(healthKey, 4.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
        p.setHealth(Math.min(hp.getValue(), p.getHealth() + 4.0)); // fill the new hearts
    }

    // ------------------------------------------------------------------ ABILITIES

    public void useAbility(Player p, int slot) {
        Element e = getElement(p);
        if (e == null) {
            p.sendActionBar(Component.text("You don't have an element yet.", NamedTextColor.RED));
            return;
        }
        Abilities.Ability ab = abilities.get(e, slot);
        if (ab == null) {
            p.sendActionBar(Component.text(e.name() + " has abilities 1-" + abilities.list(e).size() + " only", NamedTextColor.RED));
            return;
        }

        Map<String, Long> cd = cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        long now = System.currentTimeMillis();
        long ready = cd.getOrDefault(ab.name(), 0L);
        if (now < ready) {
            p.sendActionBar(Component.text(ab.name() + " ready in " + String.format("%.1fs", (ready - now) / 1000.0), NamedTextColor.RED));
            return;
        }

        if (ab.action().test(p)) {
            cd.put(ab.name(), now + ab.cooldownSeconds() * 1000L);
            p.sendActionBar(Component.text(ab.name() + "!", e.color()));
        } else {
            p.sendActionBar(Component.text(ab.name() + ": no target in sight", NamedTextColor.GRAY));
        }
    }

    // --------------------------------------------------------------------- EVENTS

    @EventHandler
    public void onJoin(PlayerJoinEvent ev) {
        Player p = ev.getPlayer();
        p.discoverRecipe(core.recipeKey());

        if (getElement(p) == null && getConfig().getBoolean("random-element-on-join", true)) {
            Element e = randomElement(null);
            setElement(p, e);
            // small delay so the title isn't lost behind the join screen
            getServer().getScheduler().runTaskLater(this, () -> {
                if (p.isOnline()) announce(p, e);
            }, 30L);
        } else {
            applyPassives(p);
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent ev) {
        Player p = ev.getPlayer();
        getServer().getScheduler().runTask(this, () -> applyPassives(p));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent ev) {
        cooldowns.remove(ev.getPlayer().getUniqueId());
        lastReroll.remove(ev.getPlayer().getUniqueId());
    }

    /** WIND passive: no fall damage. */
    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent ev) {
        if (ev.getCause() == EntityDamageEvent.DamageCause.FALL
                && ev.getEntity() instanceof Player p
                && getElement(p) == Element.WIND) {
            ev.setCancelled(true);
        }
    }

    /** FIRE passive: chance to ignite what you hit. */
    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent ev) {
        if (ev.getDamager() instanceof Player p
                && getElement(p) == Element.FIRE
                && ev.getEntity() instanceof LivingEntity target
                && !target.equals(p)
                && ThreadLocalRandom.current().nextDouble() < getConfig().getDouble("ignite-chance", 0.30)) {
            target.setFireTicks(100);
        }
    }

    /** Hotkeys: F = ability 1, Shift+F = ability 2. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent ev) {
        Player p = ev.getPlayer();
        if (!getConfig().getBoolean("hotkeys", true) || getElement(p) == null) return;
        ev.setCancelled(true);
        useAbility(p, p.isSneaking() ? 2 : 1);
    }

    /** Right-click an Elemental Core to reroll your element. */
    @EventHandler
    public void onUseCore(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_AIR && ev.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!core.isCore(ev.getItem())) return;

        Player p = ev.getPlayer();
        // let people still open chests, crafting tables etc. unless they're sneaking
        if (ev.getAction() == Action.RIGHT_CLICK_BLOCK && ev.getClickedBlock() != null
                && ev.getClickedBlock().getType().isInteractable() && !p.isSneaking()) return;

        ev.setCancelled(true);

        long now = System.currentTimeMillis();
        if (now - lastReroll.getOrDefault(p.getUniqueId(), 0L) < 500) return;
        lastReroll.put(p.getUniqueId(), now);

        EquipmentSlot hand = ev.getHand();
        if (hand == null) return;
        ItemStack inHand = p.getInventory().getItem(hand);
        if (!core.isCore(inHand)) return;
        if (inHand.getAmount() <= 1) p.getInventory().setItem(hand, null);
        else inHand.setAmount(inHand.getAmount() - 1);

        Element next = randomElement(getElement(p));
        setElement(p, next);
        announce(p, next);
    }

    // ------------------------------------------------------------------- COMMANDS

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        switch (cmd.getName().toLowerCase()) {
            case "element" -> handleElement(sender, args);
            case "ability" -> handleAbility(sender, args);
            case "ability1" -> quick(sender, 1);
            case "ability2" -> quick(sender, 2);
            case "ability3" -> quick(sender, 3);
            default -> { }
        }
        return true;
    }

    /** /a1 /a2 /a3 : silent (action bar only), perfect for keybinds. */
    private void quick(CommandSender sender, int slot) {
        if (sender instanceof Player p) useAbility(p, slot);
        else sender.sendMessage("Players only.");
    }

    private Player resolveTarget(CommandSender sender, String[] args, int idx) {
        if (args.length > idx) {
            Player t = Bukkit.getPlayerExact(args[idx]);
            if (t == null) sender.sendMessage(Component.text("Player not found: " + args[idx], NamedTextColor.RED));
            return t;
        }
        if (sender instanceof Player p) return p;
        sender.sendMessage("Console must name a player.");
        return null;
    }

    private void handleElement(CommandSender sender, String[] args) {
        if (!sender.hasPermission("elemental.admin")) {
            sender.sendMessage(Component.text("Only operators can use this command.", NamedTextColor.RED));
            return;
        }
        if (args.length == 0) {
            sender.sendMessage(Component.text("/element <fire|wind|water|earth|random|none> [player]", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("/element give [player] [amount]  (Elemental Core)", NamedTextColor.GRAY));
            return;
        }

        String sub = args[0].toLowerCase();

        if (sub.equals("give")) {
            Player target = resolveTarget(sender, args, 1);
            if (target == null) return;
            int amount = 1;
            if (args.length >= 3) {
                try {
                    amount = Math.max(1, Math.min(64, Integer.parseInt(args[2])));
                } catch (NumberFormatException ex) {
                    sender.sendMessage(Component.text("Amount must be a number.", NamedTextColor.RED));
                    return;
                }
            }
            target.getInventory().addItem(core.create(amount))
                    .values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
            sender.sendMessage(Component.text("Gave " + amount + " Elemental Core(s) to " + target.getName(), NamedTextColor.GRAY));
            return;
        }

        Player target = resolveTarget(sender, args, 1);
        if (target == null) return;

        Element el;
        switch (sub) {
            case "none", "off" -> el = null;
            case "random" -> el = randomElement(getElement(target));
            default -> {
                el = Element.fromString(sub);
                if (el == null) {
                    sender.sendMessage(Component.text("Unknown element. Use fire, wind, water, earth, random or none.", NamedTextColor.RED));
                    return;
                }
            }
        }

        setElement(target, el);
        if (el == null) {
            target.sendMessage(Component.text("Your element was removed.", NamedTextColor.GRAY));
        } else {
            announce(target, el);
        }
        if (!sender.equals(target)) {
            sender.sendMessage(Component.text(target.getName() + " is now " + (el == null ? "elementless" : el.name()), NamedTextColor.GRAY));
        }
    }

    private void handleAbility(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only.");
            return;
        }
        Element e = getElement(p);
        if (args.length == 0) {
            if (e == null) {
                p.sendMessage(Component.text("You don't have an element yet.", NamedTextColor.RED));
                return;
            }
            p.sendMessage(Component.text("--- ", NamedTextColor.DARK_GRAY).append(e.display()).append(Component.text(" ---", NamedTextColor.DARK_GRAY)));
            p.sendMessage(Component.text("Passive: " + e.passive(), NamedTextColor.GRAY));
            int i = 1;
            for (Abilities.Ability ab : abilities.list(e)) {
                p.sendMessage(Component.text("[" + i + "] /a" + i + "  " + ab.name() + " (" + ab.cooldownSeconds() + "s) - " + ab.description(), NamedTextColor.GRAY));
                i++;
            }
            return;
        }
        try {
            useAbility(p, Integer.parseInt(args[0]));
        } catch (NumberFormatException ex) {
            p.sendMessage(Component.text("Usage: /ability <1|2|3>", NamedTextColor.RED));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        String name = cmd.getName().toLowerCase();
        if (name.equals("element")) {
            if (!sender.hasPermission("elemental.admin")) return List.of();
            if (args.length == 1) return filter(List.of("fire", "wind", "water", "earth", "random", "none", "give"), args[0]);
            if (args.length == 2) return null; // default: online player names
            if (args.length == 3 && args[0].equalsIgnoreCase("give")) return filter(List.of("1", "4", "16", "64"), args[2]);
        } else if (name.equals("ability") && args.length == 1) {
            return filter(List.of("1", "2", "3"), args[0]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        return options.stream().filter(s -> s.startsWith(prefix.toLowerCase())).toList();
    }
}
