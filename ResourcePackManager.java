package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Sends your resource pack to players when they join, and tells you EXACTLY what's wrong if it won't apply.
 *
 * Set  resource-pack.url  in config.yml to a DIRECT download link to the zip. On startup the plugin downloads the file
 * once, checks it really is a zip (a lot of "share" links give an HTML page instead), works out the SHA-1 by itself
 * (a wrong SHA-1 is the other classic reason packs silently don't apply) and logs the result in the console.
 */
final class ResourcePackManager {

    private final JavaPlugin plugin;
    private volatile byte[] hash;
    private volatile String url = "";
    private volatile String problem;

    ResourcePackManager(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    boolean ready() {
        return hash != null;
    }

    /** Downloads and checks the pack in the background. */
    void prepare() {
        String configured = plugin.getConfig().getString("resource-pack.url", "").trim();
        if (configured.isEmpty()) return;
        url = configured;
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, this::download);
    }

    private void download() {
        try {
            HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS)
                    .connectTimeout(Duration.ofSeconds(20)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(3))
                    .header("User-Agent", "ElementalPowers").GET().build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());

            if (response.statusCode() != 200) {
                fail("The link answered HTTP " + response.statusCode() + " (it must be a direct, public download link).");
                return;
            }
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            long total = 0;
            byte[] first = new byte[4];
            int firstRead = 0;
            try (InputStream in = response.body()) {
                byte[] buffer = new byte[16384];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    if (firstRead < 4) {
                        int copy = Math.min(4 - firstRead, n);
                        System.arraycopy(buffer, 0, first, firstRead, copy);
                        firstRead += copy;
                    }
                    sha1.update(buffer, 0, n);
                    total += n;
                    if (total > 400L * 1024 * 1024) {
                        fail("The file is over 400 MB. Minecraft only accepts resource packs up to 250 MB.");
                        return;
                    }
                }
            }
            boolean zip = firstRead == 4 && first[0] == 'P' && first[1] == 'K' && first[2] == 3 && first[3] == 4;
            if (!zip) {
                String head = new String(first, 0, Math.max(0, firstRead), StandardCharsets.ISO_8859_1);
                fail("The link did not return a zip file (it starts with \"" + head.trim() + "\"). This almost always means it is a "
                        + "web page (Google Drive / Dropbox / MediaFire share page) instead of a direct download link.");
                return;
            }
            hash = sha1.digest();
            problem = null;
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b));
            plugin.getLogger().info("Resource pack OK: " + (total / 1024) + " KB, SHA-1 " + hex + " (" + url + ")");
        } catch (Exception ex) {
            fail("Could not download the pack: " + ex);
        }
    }

    private void fail(String reason) {
        problem = reason;
        hash = null;
        plugin.getLogger().log(Level.SEVERE, "Resource pack problem: " + reason);
    }

    /** Sends the pack to a player (does nothing if no link is configured or it failed the checks). */
    void send(Player p) {
        if (url.isEmpty()) return;
        if (hash == null) {
            if (problem != null && p.isOp()) {
                p.sendMessage(Component.text("[ElementalPowers] Resource pack not sent: " + problem, NamedTextColor.RED));
            }
            return;
        }
        boolean required = plugin.getConfig().getBoolean("resource-pack.required", false);
        String prompt = plugin.getConfig().getString("resource-pack.prompt", "ElementalPowers textures");
        UUID id = UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8));
        p.setResourcePack(id, url, hash, Component.text(prompt), required);
    }

    /** Logs what each player's game said about the pack, and tells them if it failed. */
    void onStatus(PlayerResourcePackStatusEvent ev) {
        Player p = ev.getPlayer();
        PlayerResourcePackStatusEvent.Status status = ev.getStatus();
        plugin.getLogger().info("Resource pack status for " + p.getName() + ": " + status);
        switch (status) {
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD ->
                    p.sendMessage(Component.text("[ElementalPowers] Your game couldn't load the resource pack (" + status
                            + "). Check the link is a direct download and the pack format matches your version.", NamedTextColor.RED));
            case DECLINED -> p.sendMessage(Component.text("[ElementalPowers] You declined the resource pack: the mythic weapons will look wrong. "
                    + "Enable it under Multiplayer > Edit server > Server Resource Packs.", NamedTextColor.GRAY));
            default -> { }
        }
    }
}
