package com.ayush.bansecurity;

import com.ayush.bansecurity.command.ModerationCommand;
import com.ayush.bansecurity.listener.AntiCheatListener;
import com.ayush.bansecurity.manager.PunishmentManager;
import org.bukkit.ChatColor;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class BanSecurity extends JavaPlugin {

    private File messagesFile;
    private FileConfiguration messagesConfig;

    private File bansFile;
    private FileConfiguration bansConfig;

    private PunishmentManager punishmentManager;
    private AntiCheatListener antiCheatListener;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        initCustomFiles();

        this.punishmentManager = new PunishmentManager(this);
        this.punishmentManager.loadAll();

        this.antiCheatListener = new AntiCheatListener(this);
        getServer().getPluginManager().registerEvents(this.antiCheatListener, this);
        getServer().getMessenger().registerIncomingPluginChannel(this, "minecraft:brand", this.antiCheatListener);

        ModerationCommand modCommand = new ModerationCommand(this, this.punishmentManager);
        registerCommand("ban", modCommand);
        registerCommand("unban", modCommand);
        registerCommand("ban-ip", modCommand);
        registerCommand("unban-ip", modCommand);
        registerCommand("mute", modCommand);
        registerCommand("unmute", modCommand);
        registerCommand("mute-ip", modCommand);
        registerCommand("unmute-ip", modCommand);
        registerCommand("warn", modCommand);
        registerCommand("checkban", modCommand);
        registerCommand("bansecurity", modCommand);

        getLogger().info("BanSecurity enabled successfully.");
    }

    @Override
    public void onDisable() {
        if (this.punishmentManager != null) {
            this.punishmentManager.saveAll();
        }
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getLogger().info("BanSecurity disabled.");
    }

    private void registerCommand(String name, ModerationCommand executor) {
        PluginCommand cmd = getCommand(name);
        if (cmd != null) {
            cmd.setExecutor(executor);
            cmd.setTabCompleter(executor);
        } else {
            getLogger().warning("Command not found in plugin.yml: " + name);
        }
    }

    public void initCustomFiles() {
        if (!getDataFolder().exists()) {
            //noinspection ResultIgnored
            getDataFolder().mkdirs();
        }

        this.messagesFile = new File(getDataFolder(), "messages.yml");
        if (!this.messagesFile.exists()) {
            saveResource("messages.yml", false);
        }
        this.messagesConfig = YamlConfiguration.loadConfiguration(this.messagesFile);

        this.bansFile = new File(getDataFolder(), "bans.yml");
        if (!this.bansFile.exists()) {
            saveResource("bans.yml", false);
        }
        this.bansConfig = YamlConfiguration.loadConfiguration(this.bansFile);
    }

    public void reloadAllFiles() {
        reloadConfig();
        initCustomFiles();
        if (this.punishmentManager != null) {
            this.punishmentManager.loadAll();
        }
        if (this.antiCheatListener != null) {
            this.antiCheatListener.clearTracking();
        }
    }

    public FileConfiguration getMessagesConfig() {
        return this.messagesConfig;
    }

    public FileConfiguration getBansConfig() {
        return this.bansConfig;
    }

    public void saveBansConfig() {
        try {
            this.bansConfig.save(this.bansFile);
        } catch (IOException e) {
            getLogger().severe("Failed to save bans.yml: " + e.getMessage());
        }
    }

    public String color(String text) {
        if (text == null) {
            return "";
        }
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    public String msg(String path, String fallback) {
        String prefix = this.messagesConfig != null ? this.messagesConfig.getString("prefix", "&8[&4&lBanSecurity&8] &r") : "&8[&4&lBanSecurity&8] &r";
        String raw = this.messagesConfig != null ? this.messagesConfig.getString(path, fallback) : fallback;
        return color(prefix + raw);
    }

    public List<String> msgList(String path) {
        if (this.messagesConfig == null) {
            return List.of();
        }
        List<String> lines = this.messagesConfig.getStringList(path);
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            out.add(color(line));
        }
        return out;
    }

    public ZoneId getConfiguredZone() {
        String zoneStr = getConfig().getString("timezone", "Asia/Kolkata");
        try {
            return ZoneId.of(zoneStr);
        } catch (Exception e) {
            return ZoneId.of("Asia/Kolkata");
        }
    }

    public String formatTimestamp(long epochMillis) {
        String pattern = getConfig().getString("date-format", "yyyy-MM-dd HH:mm:ss");
        DateTimeFormatter formatter;
        try {
            formatter = DateTimeFormatter.ofPattern(pattern).withZone(getConfiguredZone());
        } catch (Exception e) {
            formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(getConfiguredZone());
        }
        return formatter.format(Instant.ofEpochMilli(epochMillis));
    }
    }
      
