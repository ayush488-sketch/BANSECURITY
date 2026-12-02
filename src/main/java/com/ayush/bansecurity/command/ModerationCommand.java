package com.ayush.bansecurity.command;

import com.ayush.bansecurity.BanSecurity;
import com.ayush.bansecurity.manager.PunishmentManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class ModerationCommand implements CommandExecutor, TabCompleter {

    private final BanSecurity plugin;
    private final PunishmentManager manager;

    public ModerationCommand(BanSecurity plugin, PunishmentManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        String requiredPerm = switch (cmd) {
            case "ban" -> "bansecurity.ban";
            case "unban" -> "bansecurity.unban";
            case "ban-ip" -> "bansecurity.banip";
            case "unban-ip" -> "bansecurity.unbanip";
            case "mute" -> "bansecurity.mute";
            case "unmute" -> "bansecurity.unmute";
            case "mute-ip" -> "bansecurity.muteip";
            case "unmute-ip" -> "bansecurity.unmuteip";
            case "warn" -> "bansecurity.warn";
            case "checkban" -> "bansecurity.checkban";
            case "bansecurity" -> "bansecurity.reload";
            default -> "bansecurity.admin";
        };

        if (!sender.isOp() && !sender.hasPermission(requiredPerm) && !sender.hasPermission("bansecurity.admin")) {
            sender.sendMessage(plugin.msg("no-permission", "&cYou do not have permission to execute this command."));
            return true;
        }

        String staffName = sender.getName();
        String nowDate = plugin.formatTimestamp(System.currentTimeMillis());

        return switch (cmd) {
            case "ban" -> handleBan(sender, args, staffName, nowDate);
            case "unban" -> handleUnban(sender, args, staffName, nowDate);
            case "ban-ip" -> handleBanIp(sender, args, staffName, nowDate);
            case "unban-ip" -> handleUnbanIp(sender, args, staffName, nowDate);
            case "mute" -> handleMute(sender, args, staffName, nowDate);
            case "unmute" -> handleUnmute(sender, args, staffName, nowDate);
            case "mute-ip" -> handleMuteIp(sender, args, staffName, nowDate);
            case "unmute-ip" -> handleUnmuteIp(sender, args, staffName, nowDate);
            case "warn" -> handleWarn(sender, args, staffName, nowDate);
            case "checkban" -> handleCheckBan(sender, args);
            case "bansecurity" -> handleReload(sender, args);
            default -> false;
        };
    }

    private boolean handleBan(CommandSender sender, String[] args, String staff, String date) {
        if (args.length < 2) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/ban <username> <reason> [duration]"));
            return true;
        }
        String target = args[0];
        ParsedReasonAndDuration parsed = parseReasonAndDuration(args, 1);
        if (!parsed.valid) {
            sender.sendMessage(plugin.color("&cInvalid duration format. Use formats like 10m, 2h, 7d, 30d, or permanent."));
            return true;
        }

        PunishmentManager.PunishmentEntry entry = manager.banPlayer(target, parsed.reason, staff, parsed.durationMillis);
        broadcast("ban-broadcast", target, parsed.reason, staff, date,
                manager.formatTimeLeft(entry));
        sender.sendMessage(plugin.msg("action-success", "&aAction completed successfully."));
        return true;
    }

    private boolean handleUnban(CommandSender sender, String[] args, String staff, String date) {
        if (args.length < 1) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/unban <username> [reason]"));
            return true;
        }
        String target = args[0];
        String reason = args.length >= 2 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "Appeal approved / Unbanned";

        if (!manager.unbanPlayer(target)) {
            sender.sendMessage(plugin.color("&cPlayer &f" + target + " &cis not currently banned."));
            return true;
        }

        broadcast("unban-broadcast", target, reason, staff, date, "None");
        sender.sendMessage(plugin.msg("action-success", "&aAction completed successfully."));
        return true;
    }

    private boolean handleBanIp(CommandSender sender, String[] args, String staff, String date) {
        if (args.length < 2) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/ban-ip <username|ip> <reason> [duration]"));
            return true;
        }
        String rawTarget = args[0];
        String ip = PunishmentManager.isValidIpv4(rawTarget) ? rawTarget : manager.getKnownIp(rawTarget);
        if (ip == null) {
            sender.sendMessage(plugin.msg("target-not-found", "&cCould not find target player or IP."));
            return true;
        }

        ParsedReasonAndDuration parsed = parseReasonAndDuration(args, 1);
        if (!parsed.valid) {
            sender.sendMessage(plugin.color("&cInvalid duration format. Use formats like 10m, 2h, 7d, 30d, or permanent."));
            return true;
        }

        PunishmentManager.PunishmentEntry entry = manager.banIp(ip, parsed.reason, staff, parsed.durationMillis);
        broadcast("ban-broadcast", rawTarget + " (" + ip + ")", parsed.reason, staff, date,
                manager.formatTimeLeft(entry));
        sender.sendMessage(plugin.msg("action-success", "&aAction completed successfully."));
        return true;
    }

    private boolean handleUnbanIp(CommandSender sender, String[] args, String staff, String date) {
        if (args.length < 1) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/unban-ip <username|ip> [reason]"));
            return true;
        }
        String rawTarget = args[0];
        String ip = PunishmentManager.isValidIpv4(rawTarget) ? rawTarget : manager.getKnownIp(rawTarget);
        if (ip == null) {
            ip = rawTarget;
        }
        String reason = args.length >= 2 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "IP unbanned";

        if (!manager.unbanIp(ip)) {
            sender.sendMessage(plugin.color("&cIP &f" + ip + " &cis not currently IP-banned."));
            return true;
        }

        broadcast("unban-broadcast", rawTarget + " (" + ip + ")", reason, staff, date, "None");
        sender.sendMessage(plugin.msg("action-success", "&aAction completed successfully."));
        return true;
    }

    private boolean handleMute(CommandSender sender, String[] args, String staff, String date) {
        if (args.length < 2) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/mute <username> <reason> [duration]"));
            return true;
        }
        String target = args[0];
        ParsedReasonAndDuration parsed = parseReasonAndDuration(args, 1);
        if (!parsed.valid) {
            sender.sendMessage(plugin.color("&cInvalid duration format. Use formats like 10m, 2h, 7d, 30d, or permanent."));
            return true;
        }

        PunishmentManager.PunishmentEntry entry = manager.mutePlayer(target, parsed.reason, staff, parsed.durationMillis);
        broadcast("mute-broadcast", target, parsed.reason, staff, date,
                manager.formatTimeLeft(entry));
        sender.sendMessage(plugin.msg("action-success", "&aAction completed successfully."));
        return true;
    }

    private boolean handleUnmute(CommandSender sender, String[] args, String staff, String date) {
        if (args.length < 1) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/unmute <username> [reason]"));
            return true;
        }
        String target = args[0];
        String reason = args.length >= 2 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "Unmuted by staff";

        if (!manager.unmutePlayer(target)) {
            sender.sendMessage(plugin.color("&cPlayer &f" + target + " &cis not currently muted."));
            return true;
        }

        broadcast("unmute-broadcast", target, reason, staff, date, "None");
        sender.sendMessage(plugin.msg("action-success", "&aAction completed successfully."));
        return true;
    }

    private boolean handleMuteIp(CommandSender sender, String[] args, String staff, String date) {
        if (args.length < 2) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/mute-ip <username|ip> <reason> [duration]"));
            return true;
        }
        String rawTarget = args[0];
        String ip = PunishmentManager.isValidIpv4(rawTarget) ? rawTarget : manager.getKnownIp(rawTarget);
        if (ip == null) {
            sender.sendMessage(plugin.msg("target-not-found", "&cCould not find target player or IP."));
            return true;
        }

        ParsedReasonAndDuration parsed = parseReasonAndDuration(args, 1);
        if (!parsed.valid) {
            sender.sendMessage(plugin.color("&cInvalid duration format. Use formats like 10m, 2h, 7d, 30d, or permanent."));
            return true;
        }

        PunishmentManager.PunishmentEntry entry = manager.muteIp(ip, parsed.reason, staff, parsed.durationMillis);
        broadcast("mute-broadcast", rawTarget + " (" + ip + ")", parsed.reason, staff, date,
                manager.formatTimeLeft(entry));
        sender.sendMessage(plugin.msg("action-success", "&aAction completed successfully."));
        return true;
    }

    private boolean handleUnmuteIp(CommandSender sender, String[] args, String staff, String date) {
        if (args.length < 1) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/unmute-ip <username|ip> [reason]"));
            return true;
        }
        String rawTarget = args[0];
        String ip = PunishmentManager.isValidIpv4(rawTarget) ? rawTarget : manager.getKnownIp(rawTarget);
        if (ip == null) {
            ip = rawTarget;
        }
        String reason = args.length >= 2 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "IP unmuted";

        if (!manager.unmuteIp(ip)) {
            sender.sendMessage(plugin.color("&cIP &f" + ip + " &cis not currently IP-muted."));
            return true;
        }

        broadcast("unmute-broadcast", rawTarget + " (" + ip + ")", reason, staff, date, "None");
        sender.sendMessage(plugin.msg("action-success", "&aAction completed successfully."));
        return true;
    }

    private boolean handleWarn(CommandSender sender, String[] args, String staff, String date) {
        if (args.length < 2) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/warn <username> <reason>"));
            return true;
        }
        String target = args[0];
        String reason = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        int count = manager.addWarning(target, reason, staff);
        broadcast("warn-broadcast", target, reason + " (#" + count + ")", staff, date, "None");
        sender.sendMessage(plugin.msg("action-success", "&aAction completed successfully."));
        return true;
    }

    private boolean handleCheckBan(CommandSender sender, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/checkban <username>"));
            return true;
        }
        String target = args[0];
        PunishmentManager.PunishmentEntry ban = manager.getActivePlayerBan(target);
        PunishmentManager.PunishmentEntry mute = manager.getActivePlayerMute(target);
        String knownIp = manager.getKnownIp(target);
        PunishmentManager.PunishmentEntry ipBan = knownIp != null ? manager.getActiveIpBan(knownIp) : null;
        List<String> warns = manager.getWarnings(target);

        sender.sendMessage(plugin.color("&6&l=== Punishment Status: &f" + target + " &6&l==="));
        sender.sendMessage(plugin.color("&eBanned: &f" + (ban != null
                ? "Yes | Reason: " + ban.getReason() + " | By: " + ban.getStaff() + " | Left: " + manager.formatTimeLeft(ban)
                : "No")));
        sender.sendMessage(plugin.color("&eIP-Banned (" + (knownIp != null ? knownIp : "Unknown IP") + "): &f" + (ipBan != null
                ? "Yes | Reason: " + ipBan.getReason() + " | Left: " + manager.formatTimeLeft(ipBan)
                : "No")));
        sender.sendMessage(plugin.color("&eMuted: &f" + (mute != null
                ? "Yes | Reason: " + mute.getReason() + " | By: " + mute.getStaff() + " | Left: " + manager.formatTimeLeft(mute)
                : "No")));
        sender.sendMessage(plugin.color("&eWarnings: &f" + warns.size()));
        for (int i = 0; i < warns.size(); i++) {
            sender.sendMessage(plugin.color("&7  " + (i + 1) + ". &f" + warns.get(i)));
        }
        return true;
    }

    private boolean handleReload(CommandSender sender, String[] args) {
        if (args.length == 0 || !args[0].equalsIgnoreCase("reload")) {
            sender.sendMessage(plugin.msg("invalid-usage", "&cInvalid usage: &f%usage%")
                    .replace("%usage%", "/bansecurity reload"));
            return true;
        }
        plugin.reloadAllFiles();
        sender.sendMessage(plugin.msg("reload-success", "&aBanSecurity configuration, messages, and bans reloaded successfully."));
        return true;
    }

    private void broadcast(String path, String player, String reason, String staff, String date, String timeLeft) {
        List<String> lines = plugin.msgList(path);
        for (String line : lines) {
            String out = line
                    .replace("%player%", player)
                    .replace("%reason%", reason)
                    .replace("%staff%", staff)
                    .replace("%banned_by%", staff)
                    .replace("%date%", date)
                    .replace("%time_left%", timeLeft);
            Bukkit.broadcastMessage(out);
        }
    }

    private static class ParsedReasonAndDuration {
        final boolean valid;
        final String reason;
        final long durationMillis;

        ParsedReasonAndDuration(boolean valid, String reason, long durationMillis) {
            this.valid = valid;
            this.reason = reason;
            this.durationMillis = durationMillis;
        }
    }

    private ParsedReasonAndDuration parseReasonAndDuration(String[] args, int startIndex) {
        if (args.length - 1 > startIndex && PunishmentManager.looksLikeDuration(args[args.length - 1])) {
            long dur = PunishmentManager.parseDurationMillis(args[args.length - 1]);
            if (dur == 0L) {
                return new ParsedReasonAndDuration(false, "", 0L);
            }
            String reason = String.join(" ", Arrays.copyOfRange(args, startIndex, args.length - 1)).trim();
            if (reason.isEmpty()) {
                reason = "Rule violation";
            }
            return new ParsedReasonAndDuration(true, reason, dur);
        }

        String reason = String.join(" ", Arrays.copyOfRange(args, startIndex, args.length)).trim();
        if (reason.isEmpty()) {
            reason = "Rule violation";
        }
        return new ParsedReasonAndDuration(true, reason, -1L);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if (cmd.equals("bansecurity") && args.length == 1) {
            return List.of("reload");
        }
        if (args.length == 1) {
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                names.add(p.getName());
            }
            return names;
        }
        return List.of();
    }
    }
              
