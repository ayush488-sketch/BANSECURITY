package com.ayush.bansecurity.listener;

import com.ayush.bansecurity.BanSecurity;
import com.ayush.bansecurity.manager.PunishmentManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AntiCheatListener implements Listener, PluginMessageListener {

    private static class PlayerState {
        long lastAttackMs = 0L;
        long lastCrystalPlaceMs = 0L;
        long lastSwapMs = 0L;
        long lastXpMs = 0L;
        boolean inventoryOpen = false;
        double invMoveDistance = 0.0D;

        final Map<String, Integer> violations = new HashMap<>();
        final Map<String, Long> alertCooldowns = new HashMap<>();

        int addViolation(String checkName) {
            int next = violations.getOrDefault(checkName, 0) + 1;
            violations.put(checkName, next);
            return next;
        }

        void decayViolation(String checkName) {
            int cur = violations.getOrDefault(checkName, 0);
            if (cur > 0) {
                violations.put(checkName, cur - 1);
            }
        }
    }

    private final BanSecurity plugin;
    private final PunishmentManager punishmentManager;
    private final Map<UUID, PlayerState> states = new ConcurrentHashMap<>();

    public AntiCheatListener(BanSecurity plugin) {
        this.plugin = plugin;
        this.punishmentManager = new PunishmentManager(plugin);
        this.punishmentManager.loadAll();
    }

    public void clearTracking() {
        this.punishmentManager.loadAll();
        this.states.clear();
    }

    private PlayerState state(Player player) {
        return states.computeIfAbsent(player.getUniqueId(), id -> new PlayerState());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        punishmentManager.loadAll();
        punishmentManager.recordPlayerIp(player);

        PunishmentManager.PunishmentEntry playerBan = punishmentManager.getActivePlayerBan(player.getName());
        if (playerBan != null) {
            player.kickPlayer(punishmentManager.buildBanScreen(playerBan));
            return;
        }

        if (player.getAddress() != null && player.getAddress().getAddress() != null) {
            String ip = player.getAddress().getAddress().getHostAddress();
            PunishmentManager.PunishmentEntry ipBan = punishmentManager.getActiveIpBan(ip);
            if (ipBan != null) {
                player.kickPlayer(punishmentManager.buildBanScreen(ipBan));
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        states.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        punishmentManager.loadAll();
        Player player = event.getPlayer();

        PunishmentManager.PunishmentEntry mute = punishmentManager.getActivePlayerMute(player.getName());
        if (mute == null && player.getAddress() != null && player.getAddress().getAddress() != null) {
            mute = punishmentManager.getActiveIpMute(player.getAddress().getAddress().getHostAddress());
        }

        if (mute != null) {
            event.setCancelled(true);
            String formatted = plugin.msg("muted-chat-message",
                            "&cYou are currently muted. Reason: &f%reason% &7| &cTime left: &f%time_left%")
                    .replace("%reason%", mute.getReason())
                    .replace("%time_left%", punishmentManager.formatTimeLeft(mute));
            player.sendMessage(formatted);
        }
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!plugin.getConfig().getBoolean("anticheat.enabled", true)) {
            return;
        }
        if (!plugin.getConfig().getBoolean("anticheat.checks.client-brand.enabled", true)) {
            return;
        }
        if (player == null || !player.isOnline()) {
            return;
        }

        String raw = new String(message, StandardCharsets.UTF_8).replaceAll("[^\\x20-\\x7E]", "").trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        List<String> keywords = plugin.getConfig().getStringList("anticheat.checks.client-brand.flagged-keywords");

        for (String kw : keywords) {
            if (kw == null || kw.isBlank()) {
                continue;
            }
            String needle = kw.trim().toLowerCase(Locale.ROOT);
            if (lower.contains(needle)) {
                sendOperatorAlert(player, "Prohibited client/mod signature detected (" + raw + ")");
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (!plugin.getConfig().getBoolean("anticheat.enabled", true)) {
            return;
        }
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        PlayerState st = state(attacker);
        long now = System.currentTimeMillis();
        int ping = Math.max(0, attacker.getPing());
        double pingBlocks = (ping / 50.0D) * plugin.getConfig().getDouble("anticheat.ping-reach-compensation", 0.08D);

        // 1. Reach Check
        if (plugin.getConfig().getBoolean("anticheat.checks.combat-reach.enabled", true)) {
            Entity target = event.getEntity();
            Location eye = attacker.getEyeLocation();
            Location targetPos = target.getLocation().clone().add(0, target.getHeight() * 0.5D, 0);
            if (eye.getWorld() != null && eye.getWorld().equals(targetPos.getWorld())) {
                double dist = eye.distance(targetPos);
                double maxReach = plugin.getConfig().getDouble("anticheat.checks.combat-reach.max-reach", 3.65D) + pingBlocks;
                int minVl = plugin.getConfig().getInt("anticheat.checks.combat-reach.min-violations", 4);
                if (dist > maxReach) {
                    int vl = st.addViolation("reach");
                    if (vl >= minVl) {
                        sendOperatorAlert(attacker, String.format(Locale.ROOT, "Suspicious Combat Reach (%.2f blocks)", dist));
                    }
                } else {
                    st.decayViolation("reach");
                }
            }
        }

        // 2. Angle Check
        if (plugin.getConfig().getBoolean("anticheat.checks.combat-angle.enabled", true)) {
            Vector dir = attacker.getLocation().getDirection().normalize();
            Vector toTarget = event.getEntity().getLocation().clone()
                    .add(0, event.getEntity().getHeight() * 0.5D, 0)
                    .subtract(attacker.getEyeLocation()).toVector();
            if (toTarget.lengthSquared() > 0.0001D) {
                toTarget.normalize();
                double angleDeg = Math.toDegrees(dir.angle(toTarget));
                double maxAngle = plugin.getConfig().getDouble("anticheat.checks.combat-angle.max-angle", 72.0D);
                int minVl = plugin.getConfig().getInt("anticheat.checks.combat-angle.min-violations", 5);
                if (angleDeg > maxAngle) {
                    int vl = st.addViolation("angle");
                    if (vl >= minVl) {
                        sendOperatorAlert(attacker, String.format(Locale.ROOT, "Suspicious Hit Angle (%.1f deg)", angleDeg));
                    }
                } else {
                    st.decayViolation("angle");
                }
            }
        }

        // 3. Rapid Attack / Macro CPS Check
        if (plugin.getConfig().getBoolean("anticheat.checks.rapid-attack.enabled", true)) {
            long minInterval = plugin.getConfig().getLong("anticheat.checks.rapid-attack.min-attack-interval-ms", 140L);
            int minVl = plugin.getConfig().getInt("anticheat.checks.rapid-attack.min-violations", 6);
            if (st.lastAttackMs > 0L) {
                long diff = now - st.lastAttackMs;
                if (diff < minInterval) {
                    int vl = st.addViolation("rapid-attack");
                    if (vl >= minVl) {
                        sendOperatorAlert(attacker, "Suspicious Fast Attack / Auto-Clicker (" + diff + "ms interval)");
                    }
                } else {
                    st.decayViolation("rapid-attack");
                }
            }
            st.lastAttackMs = now;
        }

        // 4. Criticals / Fall Pattern Check
        if (plugin.getConfig().getBoolean("anticheat.checks.critical-pattern.enabled", true)) {
            int minVl = plugin.getConfig().getInt("anticheat.checks.critical-pattern.min-violations", 6);
            boolean suspiciousCrit = !attacker.isOnGround()
                    && attacker.getFallDistance() > 0.05F
                    && attacker.getFallDistance() < 0.08F
                    && !attacker.isGliding()
                    && !attacker.isFlying()
                    && !attacker.isInsideVehicle()
                    && !attacker.hasPotionEffect(PotionEffectType.LEVITATION);
            if (suspiciousCrit) {
                int vl = st.addViolation("crit-pattern");
                if (vl >= minVl) {
                    sendOperatorAlert(attacker, "Suspicious Critical Hit Pattern");
                }
            } else {
                st.decayViolation("crit-pattern");
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!plugin.getConfig().getBoolean("anticheat.enabled", true)) {
            return;
        }
        if (!plugin.getConfig().getBoolean("anticheat.checks.crystal-macro.enabled", true)) {
            return;
        }
        if (event.getBlockPlaced().getType() == Material.OBSIDIAN || event.getBlockPlaced().getType() == Material.RESPAWN_ANCHOR) {
            state(event.getPlayer()).lastCrystalPlaceMs = System.currentTimeMillis();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (!plugin.getConfig().getBoolean("anticheat.enabled", true)) {
            return;
        }
        Player player = event.getPlayer();
        PlayerState st = state(player);
        long now = System.currentTimeMillis();

        if (plugin.getConfig().getBoolean("anticheat.checks.crystal-macro.enabled", true)) {
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getItem() != null
                    && event.getItem().getType() == Material.END_CRYSTAL) {
                st.lastCrystalPlaceMs = now;
            } else if (event.getAction() == Action.LEFT_CLICK_BLOCK || event.getAction() == Action.LEFT_CLICK_AIR) {
                if (st.lastCrystalPlaceMs > 0L) {
                    long diff = now - st.lastCrystalPlaceMs;
                    long minCycle = plugin.getConfig().getLong("anticheat.checks.crystal-macro.min-cycle-ms", 95L);
                    int minVl = plugin.getConfig().getInt("anticheat.checks.crystal-macro.min-violations", 5);
                    if (diff < minCycle) {
                        int vl = st.addViolation("crystal-macro");
                        if (vl >= minVl) {
                            sendOperatorAlert(player, "Suspicious Crystal / Swap Macro Timing (" + diff + "ms)");
                        }
                        st.lastCrystalPlaceMs = 0L;
                    }
                }
            }
        }

        if (plugin.getConfig().getBoolean("anticheat.checks.fast-xp.enabled", true)) {
            if (event.getItem() != null && event.getItem().getType() == Material.EXPERIENCE_BOTTLE) {
                long minXp = plugin.getConfig().getLong("anticheat.checks.fast-xp.min-xp-interval-ms", 75L);
                int minVl = plugin.getConfig().getInt("anticheat.checks.fast-xp.min-violations", 6);
                if (st.lastXpMs > 0L) {
                    long diff = now - st.lastXpMs;
                    if (diff < minXp) {
                        int vl = st.addViolation("fast-xp");
                        if (vl >= minVl) {
                            sendOperatorAlert(player, "Suspicious Fast XP Macro (" + diff + "ms interval)");
                        }
                    } else {
                        st.decayViolation("fast-xp");
                    }
                }
                st.lastXpMs = now;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (!plugin.getConfig().getBoolean("anticheat.enabled", true)) {
            return;
        }
        if (!plugin.getConfig().getBoolean("anticheat.checks.fast-totem-swap.enabled", true)) {
            return;
        }
        Player player = event.getPlayer();
        PlayerState st = state(player);
        long now = System.currentTimeMillis();
        long minSwap = plugin.getConfig().getLong("anticheat.checks.fast-totem-swap.min-swap-interval-ms", 110L);
        int minVl = plugin.getConfig().getInt("anticheat.checks.fast-totem-swap.min-violations", 5);

        if (st.lastSwapMs > 0L) {
            long diff = now - st.lastSwapMs;
            if (diff < minSwap) {
                int vl = st.addViolation("fast-swap");
                if (vl >= minVl) {
                    sendOperatorAlert(player, "Suspicious Fast Offhand/Totem Swap (" + diff + "ms)");
                }
            } else {
                st.decayViolation("fast-swap");
            }
        }
        st.lastSwapMs = now;
    }

    @EventHandler
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player) {
            PlayerState st = state(player);
            st.inventoryOpen = true;
            st.invMoveDistance = 0.0D;
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            PlayerState st = state(player);
            st.inventoryOpen = false;
            st.invMoveDistance = 0.0D;
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            InventoryView view = event.getView();
            if (view != null) {
                state(player).inventoryOpen = true;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!plugin.getConfig().getBoolean("anticheat.enabled", true)) {
            return;
        }
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || from.getWorld() == null || !from.getWorld().equals(to.getWorld())) {
            return;
        }

        PlayerState st = state(player);
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double horizDist = Math.hypot(dx, dz);
        double dy = to.getY() - from.getY();

        int ping = Math.max(0, player.getPing());
        double pingMoveComp = (ping / 50.0D) * plugin.getConfig().getDouble("anticheat.ping-move-compensation", 0.06D);

        // InvMove check
        if (plugin.getConfig().getBoolean("anticheat.checks.inv-move.enabled", true) && st.inventoryOpen) {
            st.invMoveDistance += horizDist;
            double threshold = plugin.getConfig().getDouble("anticheat.checks.inv-move.min-move-distance", 0.45D) + pingMoveComp;
            int minVl = plugin.getConfig().getInt("anticheat.checks.inv-move.min-violations", 5);
            if (st.invMoveDistance >= threshold) {
                int vl = st.addViolation("inv-move");
                st.invMoveDistance = 0.0D;
                if (vl >= minVl) {
                    sendOperatorAlert(player, "Suspicious Movement While Inventory Open (InvMove)");
                }
            }
        }

        // NoSlowdown check while using/blocking item
        if (plugin.getConfig().getBoolean("anticheat.checks.no-slowdown.enabled", true)
                && player.isHandRaised() && player.isSprinting() && !player.isGliding()) {
            double maxUseDist = plugin.getConfig().getDouble("anticheat.checks.no-slowdown.max-use-sprint-dist", 0.36D) + pingMoveComp;
            int minVl = plugin.getConfig().getInt("anticheat.checks.no-slowdown.min-violations", 5);
            if (horizDist > maxUseDist) {
                int vl = st.addViolation("no-slowdown");
                if (vl >= minVl) {
                    sendOperatorAlert(player, String.format(Locale.ROOT, "Suspicious Speed While Using Item (%.2f)", horizDist));
                }
            } else {
                st.decayViolation("no-slowdown");
            }
        }

        // Movement / Fly / Ascent anomaly check
        if (plugin.getConfig().getBoolean("anticheat.checks.movement-anomaly.enabled", true)) {
            boolean allowedVertical = player.isGliding()
                    || player.isFlying()
                    || player.isInsideVehicle()
                    || player.hasPotionEffect(PotionEffectType.LEVITATION)
                    || player.hasPotionEffect(PotionEffectType.JUMP_BOOST)
                    || player.getVelocity().getY() > 0.35D;

            double maxGain = plugin.getConfig().getDouble("anticheat.checks.movement-anomaly.max-vertical-gain", 0.65D) + pingMoveComp;
            int minVl = plugin.getConfig().getInt("anticheat.checks.movement-anomaly.min-violations", 5);

            if (!allowedVertical && dy > maxGain) {
                int vl = st.addViolation("move-anomaly");
                if (vl >= minVl) {
                    sendOperatorAlert(player, String.format(Locale.ROOT, "Suspicious Vertical Movement (%.2f blocks)", dy));
                }
            } else {
                st.decayViolation("move-anomaly");
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player player)) {
            return;
        }
        if (!plugin.getConfig().getBoolean("anticheat.enabled", true)) {
            return;
        }
        if (event.getEntityType().name().contains("EXPERIENCE")) {
            PlayerState st = state(player);
                        long now = System.currentTimeMillis();
            long minXp = plugin.getConfig().getLong("anticheat.checks.fast-xp.min-xp-interval-ms", 75L);
            int minVl = plugin.getConfig().getInt("anticheat.checks.fast-xp.min-violations", 6);
            if (st.lastXpMs > 0L && (now - st.lastXpMs) < minXp) {
                int vl = st.addViolation("fast-xp");
                if (vl >= minVl) {
                    sendOperatorAlert(player, "Suspicious Rapid XP Bottle Spam");
                }
            }
            st.lastXpMs = now;
        }
    }

    public void sendOperatorAlert(Player suspect, String reason) {
        PlayerState st = state(suspect);
        long now = System.currentTimeMillis();
        long cooldownMs = Math.max(1L, plugin.getConfig().getLong("anticheat.alert-cooldown-seconds", 10L)) * 1000L;

        String key = reason.toLowerCase(Locale.ROOT);
        Long lastSent = st.alertCooldowns.get(key);
        if (lastSent != null && (now - lastSent) < cooldownMs) {
            return;
        }
        st.alertCooldowns.put(key, now);

        String formattedTime = plugin.formatTimestamp(now);
        String pingStr = String.valueOf(Math.max(0, suspect.getPing()));

        List<String> lines = plugin.msgList("anticheat-alert");
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.isOp() || online.hasPermission("bansecurity.alerts")) {
                for (String line : lines) {
                    String out = line
                            .replace("%player%", suspect.getName())
                            .replace("%reason%", reason)
                            .replace("%time%", formattedTime)
                            .replace("%ping%", pingStr);
                    online.sendMessage(out);
                }
            }
        }
    }
}
