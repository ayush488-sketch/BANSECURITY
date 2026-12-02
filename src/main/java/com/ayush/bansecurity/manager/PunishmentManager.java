package com.ayush.bansecurity.manager;

import com.ayush.bansecurity.BanSecurity;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class PunishmentManager {

    public static class PunishmentEntry {
        private final String target;
        private final String reason;
        private final String staff;
        private final long createdAt;
        private final long expiresAt; // -1 for permanent

        public PunishmentEntry(String target, String reason, String staff, long createdAt, long expiresAt) {
            this.target = target;
            this.reason = reason;
            this.staff = staff;
            this.createdAt = createdAt;
            this.expiresAt = expiresAt;
        }

        public String getTarget() {
            return target;
        }

        public String getReason() {
            return reason;
        }

        public String getStaff() {
            return staff;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public long getExpiresAt() {
            return expiresAt;
        }

        public boolean isPermanent() {
            return expiresAt < 0;
        }

        public boolean isExpired(long now) {
            return !isPermanent() && now >= expiresAt;
        }
    }

    private final BanSecurity plugin;

    private final Map<String, PunishmentEntry> playerBans = new HashMap<>();
    private final Map<String, PunishmentEntry> ipBans = new HashMap<>();
    private final Map<String, PunishmentEntry> playerMutes = new HashMap<>();
    private final Map<String, PunishmentEntry> ipMutes = new HashMap<>();
    private final Map<String, List<String>> warnings = new HashMap<>();
    private final Map<String, String> knownIps = new HashMap<>();

    public PunishmentManager(BanSecurity plugin) {
        this.plugin = plugin;
    }

    public void loadAll() {
        playerBans.clear();
        ipBans.clear();
        playerMutes.clear();
        ipMutes.clear();
        warnings.clear();
        knownIps.clear();

        FileConfiguration cfg = plugin.getBansConfig();
        loadSection(cfg.getConfigurationSection("bans"), playerBans);
        loadSection(cfg.getConfigurationSection("ip-bans"), ipBans);
        loadSection(cfg.getConfigurationSection("mutes"), playerMutes);
        loadSection(cfg.getConfigurationSection("ip-mutes"), ipMutes);

        ConfigurationSection warnSec = cfg.getConfigurationSection("warnings");
        if (warnSec != null) {
            for (String key : warnSec.getKeys(false)) {
                warnings.put(key.toLowerCase(Locale.ROOT), new ArrayList<>(warnSec.getStringList(key)));
            }
        }

        ConfigurationSection ipSec = cfg.getConfigurationSection("known-ips");
        if (ipSec != null) {
            for (String key : ipSec.getKeys(false)) {
                String ip = ipSec.getString(key);
                if (ip != null && !ip.isBlank()) {
                    knownIps.put(key.toLowerCase(Locale.ROOT), ip.trim());
                }
            }
        }
    }

    private void loadSection(ConfigurationSection sec, Map<String, PunishmentEntry> targetMap) {
        if (sec == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (String key : sec.getKeys(false)) {
            ConfigurationSection entrySec = sec.getConfigurationSection(key);
            if (entrySec == null) {
                continue;
            }
            String target = entrySec.getString("target", key);
            String reason = entrySec.getString("reason", "No reason specified");
            String staff = entrySec.getString("staff", "Console");
            long createdAt = entrySec.getLong("created-at", now);
            long expiresAt = entrySec.getLong("expires-at", -1L);
            PunishmentEntry entry = new PunishmentEntry(target, reason, staff, createdAt, expiresAt);
            if (!entry.isExpired(now)) {
                targetMap.put(key.toLowerCase(Locale.ROOT), entry);
            }
        }
    }

    public void saveAll() {
        FileConfiguration cfg = plugin.getBansConfig();
        cfg.set("bans", null);
        cfg.set("ip-bans", null);
        cfg.set("mutes", null);
        cfg.set("ip-mutes", null);
        cfg.set("warnings", null);
        cfg.set("known-ips", null);

        saveSection(cfg.createSection("bans"), playerBans);
        saveSection(cfg.createSection("ip-bans"), ipBans);
        saveSection(cfg.createSection("mutes"), playerMutes);
        saveSection(cfg.createSection("ip-mutes"), ipMutes);

        ConfigurationSection warnSec = cfg.createSection("warnings");
        for (Map.Entry<String, List<String>> e : warnings.entrySet()) {
            warnSec.set(e.getKey(), e.getValue());
        }

        ConfigurationSection ipSec = cfg.createSection("known-ips");
        for (Map.Entry<String, String> e : knownIps.entrySet()) {
            ipSec.set(e.getKey(), e.getValue());
        }

        plugin.saveBansConfig();
    }

    private void saveSection(ConfigurationSection sec, Map<String, PunishmentEntry> map) {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, PunishmentEntry> e : map.entrySet()) {
            PunishmentEntry entry = e.getValue();
            if (entry.isExpired(now)) {
                continue;
            }
            ConfigurationSection sub = sec.createSection(e.getKey());
            sub.set("target", entry.getTarget());
            sub.set("reason", entry.getReason());
            sub.set("staff", entry.getStaff());
            sub.set("created-at", entry.getCreatedAt());
            sub.set("expires-at", entry.getExpiresAt());
        }
    }

    public void recordPlayerIp(Player player) {
        if (player == null || player.getAddress() == null || player.getAddress().getAddress() == null) {
            return;
        }
        String ip = player.getAddress().getAddress().getHostAddress();
        knownIps.put(player.getName().toLowerCase(Locale.ROOT), ip);
        saveAll();
    }

    public String getKnownIp(String playerName) {
        if (playerName == null) {
            return null;
        }
        Player online = Bukkit.getPlayerExact(playerName);
        if (online != null && online.getAddress() != null && online.getAddress().getAddress() != null) {
            String ip = online.getAddress().getAddress().getHostAddress();
            knownIps.put(playerName.toLowerCase(Locale.ROOT), ip);
            return ip;
        }
        return knownIps.get(playerName.toLowerCase(Locale.ROOT));
    }

    public PunishmentEntry banPlayer(String playerName, String reason, String staff, long durationMillis) {
        long now = System.currentTimeMillis();
        long expiresAt = durationMillis > 0 ? now + durationMillis : -1L;
        PunishmentEntry entry = new PunishmentEntry(playerName, reason, staff, now, expiresAt);
        playerBans.put(playerName.toLowerCase(Locale.ROOT), entry);
        saveAll();

        Player online = Bukkit.getPlayerExact(playerName);
        if (online != null) {
            online.kickPlayer(buildBanScreen(entry));
        }
        return entry;
    }

    public boolean unbanPlayer(String playerName) {
        PunishmentEntry removed = playerBans.remove(playerName.toLowerCase(Locale.ROOT));
        saveAll();
        return removed != null;
    }

    public PunishmentEntry getActivePlayerBan(String playerName) {
        if (playerName == null) {
            return null;
        }
        String key = playerName.toLowerCase(Locale.ROOT);
        PunishmentEntry entry = playerBans.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired(System.currentTimeMillis())) {
            playerBans.remove(key);
            saveAll();
            return null;
        }
        return entry;
    }

    public PunishmentEntry banIp(String ip, String reason, String staff, long durationMillis) {
        long now = System.currentTimeMillis();
        long expiresAt = durationMillis > 0 ? now + durationMillis : -1L;
        PunishmentEntry entry = new PunishmentEntry(ip, reason, staff, now, expiresAt);
        ipBans.put(ip.toLowerCase(Locale.ROOT), entry);
        saveAll();

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getAddress() != null && online.getAddress().getAddress() != null) {
                String pIp = online.getAddress().getAddress().getHostAddress();
                if (pIp.equalsIgnoreCase(ip)) {
                    online.kickPlayer(buildBanScreen(entry));
                }
            }
        }
        return entry;
    }

    public boolean unbanIp(String ip) {
        PunishmentEntry removed = ipBans.remove(ip.toLowerCase(Locale.ROOT));
        saveAll();
        return removed != null;
    }

    public PunishmentEntry getActiveIpBan(String ip) {
        if (ip == null) {
            return null;
        }
        String key = ip.toLowerCase(Locale.ROOT);
        PunishmentEntry entry = ipBans.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired(System.currentTimeMillis())) {
            ipBans.remove(key);
            saveAll();
            return null;
        }
        return entry;
    }

    public PunishmentEntry mutePlayer(String playerName, String reason, String staff, long durationMillis) {
        long now = System.currentTimeMillis();
        long expiresAt = durationMillis > 0 ? now + durationMillis : -1L;
        PunishmentEntry entry = new PunishmentEntry(playerName, reason, staff, now, expiresAt);
        playerMutes.put(playerName.toLowerCase(Locale.ROOT), entry);
        saveAll();
        return entry;
    }

    public boolean unmutePlayer(String playerName) {
        PunishmentEntry removed = playerMutes.remove(playerName.toLowerCase(Locale.ROOT));
        saveAll();
        return removed != null;
    }

    public PunishmentEntry getActivePlayerMute(String playerName) {
        if (playerName == null) {
            return null;
        }
        String key = playerName.toLowerCase(Locale.ROOT);
        PunishmentEntry entry = playerMutes.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired(System.currentTimeMillis())) {
            playerMutes.remove(key);
            saveAll();
            return null;
        }
        return entry;
    }

    public PunishmentEntry muteIp(String ip, String reason, String staff, long durationMillis) {
        long now = System.currentTimeMillis();
        long expiresAt = durationMillis > 0 ? now + durationMillis : -1L;
        PunishmentEntry entry = new PunishmentEntry(ip, reason, staff, now, expiresAt);
        ipMutes.put(ip.toLowerCase(Locale.ROOT), entry);
        saveAll();
        return entry;
    }

    public boolean unmuteIp(String ip) {
        PunishmentEntry removed = ipMutes.remove(ip.toLowerCase(Locale.ROOT));
        saveAll();
        return removed != null;
    }

    public PunishmentEntry getActiveIpMute(String ip) {
        if (ip == null) {
            return null;
        }
        String key = ip.toLowerCase(Locale.ROOT);
        PunishmentEntry entry = ipMutes.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired(System.currentTimeMillis())) {
            ipMutes.remove(key);
            saveAll();
            return null;
        }
        return entry;
    }

    public int addWarning(String playerName, String reason, String staff) {
        String key = playerName.toLowerCase(Locale.ROOT);
        List<String> list = warnings.computeIfAbsent(key, k -> new ArrayList<>());
        String line = reason + " (by " + staff + " on " + plugin.formatTimestamp(System.currentTimeMillis()) + ")";
        list.add(line);
        saveAll();
        return list.size();
    }

    public List<String> getWarnings(String playerName) {
        return warnings.getOrDefault(playerName.toLowerCase(Locale.ROOT), List.of());
    }

    public String formatDurationLabel(PunishmentEntry entry) {
        if (entry == null || entry.isPermanent()) {
            return "Permanent";
        }
        long totalSeconds = Math.max(1L, (entry.getExpiresAt() - entry.getCreatedAt()) / 1000L);
        return formatSeconds(totalSeconds);
    }

    public String formatTimeLeft(PunishmentEntry entry) {
        if (entry == null) {
            return "N/A";
        }
        if (entry.isPermanent()) {
            return "Permanent";
        }
        long remainingMs = entry.getExpiresAt() - System.currentTimeMillis();
        if (remainingMs <= 0L) {
            return "Expired";
        }
        return formatSeconds(Math.max(1L, remainingMs / 1000L));
    }

    private String formatSeconds(long seconds) {
        long days = seconds / 86400L;
        long remAfterDays = seconds % 86400L;
        long hours = remAfterDays / 3600L;
        long remAfterHours = remAfterDays % 3600L;
        long minutes = remAfterHours / 60L;
        long secs = remAfterHours % 60L;

        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append("d ");
        if (hours > 0) sb.append(hours).append("h ");
        if (minutes > 0) sb.append(minutes).append("m ");
        if (secs > 0 || sb.length() == 0) sb.append(secs).append("s");
        return sb.toString().trim();
    }

    public String buildBanScreen(PunishmentEntry entry) {
        List<String> lines = plugin.getBansConfig().getStringList("ban-screen");
        if (lines.isEmpty()) {
            lines = List.of(
                    "&6&lBLAZESMP",
                    "&c&lPLAYERNAME: &f%player%",
                    "&e&lREASON: &f%reason%",
                    "&b&lDURATION: &f%duration%",
                    "&a&lBANNED ON: &f%banned_on%",
                    "&d&lBANNED BY: &f%banned_by%",
                    "&a&lTIME LEFT: &f%time_left%",
                    "&e&lYOU CAN ALWAYS APPEAL ON: &9&nhttps://discord.gg/hHtpdZZ7hB"
            );
        }

        String durationText = formatDurationLabel(entry);
        String bannedOnText = plugin.formatTimestamp(entry.getCreatedAt());
        String timeLeftText = formatTimeLeft(entry);

        List<String> rendered = new ArrayList<>(lines.size());
        for (String line : lines) {
            String replaced = line
                    .replace("%player%", entry.getTarget())
                    .replace("%reason%", entry.getReason())
                    .replace("%duration%", durationText)
                    .replace("%banned_on%", bannedOnText)
                    .replace("%banned_by%", entry.getStaff())
                    .replace("%time_left%", timeLeftText);
            rendered.add(plugin.color(replaced));
        }
        return String.join("\n", rendered);
    }

    public static long parseDurationMillis(String input) {
        if (input == null || input.isBlank()) {
            return -1L;
        }
        String lower = input.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("perm") || lower.equals("permanent") || lower.equals("forever")) {
            return -1L;
        }
        char unit = lower.charAt(lower.length() - 1);
        String numPart = Character.isDigit(unit) ? lower : lower.substring(0, lower.length() - 1);
        long value;
        try {
            value = Long.parseLong(numPart);
        } catch (NumberFormatException e) {
            return 0L; // invalid duration token
        }
        if (value <= 0L) {
            return 0L;
        }
        if (Character.isDigit(unit)) {
            return value * 1000L;
        }
        return switch (unit) {
            case 's' -> value * 1000L;
            case 'm' -> value * 60_000L;
            case 'h' -> value * 3_600_000L;
            case 'd' -> value * 86_400_000L;
            case 'w' -> value * 604_800_000L;
            default -> 0L;
        };
    }

    public static boolean looksLikeDuration(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        String lower = token.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("perm") || lower.equals("permanent") || lower.equals("forever")) {
            return true;
        }
        return lower.matches("\\d+[smhdw]?");
    }

    public static boolean isValidIpv4(String text) {
        if (text == null) {
            return false;
        }
        return text.matches("((25[0-5]|(2[0-4]|1\\d|[1-9]|)\\d)\\.){3}(25[0-5]|(2[0-4]|1\\d|[1-9]|)\\d)");
    }
  }
                  
