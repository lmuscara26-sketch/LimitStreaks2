package com.limitsmp.streaks;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import org.bukkit.OfflinePlayer;
import org.bukkit.command.TabCompleter;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class LimitStreaks extends JavaPlugin implements Listener, TabCompleter {

    private static final int MAX_STREAK = 10;
    private final Map<UUID, Integer> streaks = new HashMap<>();
    private File dataFile;
    private NamespacedKey heartKey;
    private final Map<UUID, BossBar> bars = new HashMap<>();

    @Override
    public void onEnable() {
        heartKey = new NamespacedKey(this, "streak_hearts");
        dataFile = new File(getDataFolder(), "streaks.yml");
        load();
        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("limit") != null) getCommand("limit").setTabCompleter(this);
    }

    @Override
    public void onDisable() {
        save();
        for (Player p : Bukkit.getOnlinePlayers()) {
            clearRewards(p);
            BossBar bar = bars.remove(p.getUniqueId());
            if (bar != null) p.hideBossBar(bar);
        }
    }

    // ---------- Reward tiers ----------

    /** Total extra hearts earned at a given streak. */
    private int heartsFor(int s) {
        if (s >= 8) return 5;
        if (s >= 5) return 4;
        if (s >= 4) return 3;
        if (s >= 2) return 2;
        if (s >= 1) return 1;
        return 0;
    }

    /** Applies everything the player should have for their current streak. */
    private void applyRewards(Player p) {
        int s = streaks.getOrDefault(p.getUniqueId(), 0);

        // Extra hearts (1 heart = 2 health)
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp != null) {
            hp.removeModifier(heartKey);
            int hearts = heartsFor(s);
            if (hearts > 0) {
                hp.addModifier(new AttributeModifier(heartKey, hearts * 2.0,
                        AttributeModifier.Operation.ADD_NUMBER));
            }
        }

        if (s >= 3) infinite(p, PotionEffectType.SPEED, 0);
        if (s >= 6) infinite(p, PotionEffectType.FIRE_RESISTANCE, 0);
        if (s >= 7) infinite(p, PotionEffectType.WEAVING, 0);
        if (s >= 9) infinite(p, PotionEffectType.STRENGTH, 0);

        updateHud(p);
    }

    private void infinite(Player p, PotionEffectType type, int amp) {
        p.addPotionEffect(new PotionEffect(type, PotionEffect.INFINITE_DURATION, amp, true, false, true));
    }

    private void clearRewards(Player p) {
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp != null) hp.removeModifier(heartKey);
        p.removePotionEffect(PotionEffectType.SPEED);
        p.removePotionEffect(PotionEffectType.FIRE_RESISTANCE);
        p.removePotionEffect(PotionEffectType.WEAVING);
        p.removePotionEffect(PotionEffectType.STRENGTH);
    }

    /** Short description of what a given streak level unlocks. */
    private String rewardName(int s) {
        return switch (s) {
            case 1 -> "+1 heart";
            case 2 -> "+2 hearts total";
            case 3 -> "Infinite Speed I";
            case 4 -> "+3 hearts total";
            case 5 -> "+4 hearts total";
            case 6 -> "Infinite Fire Resistance";
            case 7 -> "Infinite Weaving";
            case 8 -> "+5 hearts total";
            case 9 -> "Infinite Strength I";
            case 10 -> "An unenchanted Mace!";
            default -> null;
        };
    }

    private void announce(Player p, int s) {
        String msg = rewardName(s);
        if (msg != null) {
            p.sendMessage(ChatColor.GOLD + "Streak " + s + ": " + ChatColor.YELLOW + msg);
        }
        if (s == MAX_STREAK) {
            Bukkit.broadcastMessage(ChatColor.RED + p.getName() + ChatColor.GOLD
                    + " has hit the LIMIT with a " + MAX_STREAK + " killstreak!");
        }
    }

    // ---------- HUD ----------

    private void updateHud(Player p) {
        int s = streaks.getOrDefault(p.getUniqueId(), 0);

        NamedTextColor color = s >= MAX_STREAK ? NamedTextColor.RED
                : s >= 7 ? NamedTextColor.GOLD
                : s >= 4 ? NamedTextColor.YELLOW
                : s >= 1 ? NamedTextColor.GREEN
                : NamedTextColor.GRAY;

        Component title = Component.text("LIMIT LEVEL ", NamedTextColor.WHITE, TextDecoration.BOLD)
                .append(Component.text(s + "/" + MAX_STREAK, color, TextDecoration.BOLD));
        if (s >= MAX_STREAK) {
            title = title.append(Component.text("  LIMIT BROKEN", NamedTextColor.RED, TextDecoration.BOLD));
        } else {
            title = title.append(Component.text("  Next: " + rewardName(s + 1), NamedTextColor.GRAY));
        }

        BossBar.Color barColor = s >= MAX_STREAK ? BossBar.Color.RED
                : s >= 7 ? BossBar.Color.YELLOW
                : s >= 4 ? BossBar.Color.GREEN
                : s >= 1 ? BossBar.Color.BLUE
                : BossBar.Color.WHITE;
        BossBar.Overlay overlay = BossBar.Overlay.NOTCHED_10;
        float progress = Math.min(1f, s / (float) MAX_STREAK);

        BossBar bar = bars.get(p.getUniqueId());
        if (bar == null) {
            bar = BossBar.bossBar(title, progress, barColor, overlay);
            bars.put(p.getUniqueId(), bar);
            p.showBossBar(bar);
        } else {
            bar.name(title);
            bar.progress(progress);
            bar.color(barColor);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        BossBar bar = bars.remove(e.getPlayer().getUniqueId());
        if (bar != null) e.getPlayer().hideBossBar(bar);
    }

    // ---------- Events ----------

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();

        // Victim loses their streak
        int lost = streaks.getOrDefault(victim.getUniqueId(), 0);
        streaks.remove(victim.getUniqueId());
        clearRewards(victim);
        updateHud(victim);
        if (lost >= 3 && killer != null) {
            Bukkit.broadcastMessage(ChatColor.RED + killer.getName() + ChatColor.GRAY
                    + " ended " + victim.getName() + "'s " + lost + " killstreak!");
        }

        // Killer gains one
        if (killer != null && !killer.equals(victim)) {
            int s = Math.min(MAX_STREAK, streaks.getOrDefault(killer.getUniqueId(), 0) + 1);
            boolean newTier = s > streaks.getOrDefault(killer.getUniqueId(), 0);
            streaks.put(killer.getUniqueId(), s);
            applyRewards(killer);
            if (newTier) {
                announce(killer, s);
                if (s == MAX_STREAK) giveMace(killer);
            }
        }
        save();
    }

    private void giveMace(Player p) {
        ItemStack mace = new ItemStack(Material.MACE);
        Map<Integer, ItemStack> leftover = p.getInventory().addItem(mace);
        leftover.values().forEach(i -> p.getWorld().dropItemNaturally(p.getLocation(), i));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        applyRewards(e.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        // Streak is 0 after death, so this just makes sure everything is clean
        Bukkit.getScheduler().runTask(this, () -> applyRewards(e.getPlayer()));
    }

    @EventHandler
    public void onConsume(PlayerItemConsumeEvent e) {
        // Milk clears effects, so give them back right after
        if (e.getItem().getType() == Material.MILK_BUCKET) {
            Player p = e.getPlayer();
            Bukkit.getScheduler().runTask(this, () -> applyRewards(p));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("list")) {
            showList(sender);
        } else {
            showInfo(sender);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (args.length == 1 && "list".startsWith(args[0].toLowerCase())) return List.of("list");
        return List.of();
    }

    private void showInfo(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "=== " + ChatColor.BOLD + "Limit SMP" + ChatColor.RESET
                + ChatColor.GOLD + " ===");
        sender.sendMessage(ChatColor.GRAY + "Kill players without dying to raise your "
                + ChatColor.WHITE + "Limit Level" + ChatColor.GRAY + " (max " + MAX_STREAK + "). "
                + "Each level unlocks a reward. Rewards stack, and you lose them all when you die.");
        for (int i = 1; i <= MAX_STREAK; i++) {
            sender.sendMessage(ChatColor.YELLOW + " " + i + (i == 1 ? " kill" : " kills")
                    + ChatColor.DARK_GRAY + " - " + ChatColor.WHITE + rewardName(i));
        }
        if (sender instanceof Player p) {
            int s = streaks.getOrDefault(p.getUniqueId(), 0);
            sender.sendMessage(ChatColor.GOLD + "Your Limit Level: " + ChatColor.YELLOW + s + "/" + MAX_STREAK);
        }
        sender.sendMessage(ChatColor.GRAY + "Use " + ChatColor.WHITE + "/limit list"
                + ChatColor.GRAY + " to see everyone's level.");
    }

    private void showList(CommandSender sender) {
        // Online players always show; offline players only if they have a streak
        Map<UUID, Integer> all = new HashMap<>();
        for (Player p : Bukkit.getOnlinePlayers()) all.put(p.getUniqueId(), streaks.getOrDefault(p.getUniqueId(), 0));
        streaks.forEach((id, s) -> { if (s > 0) all.putIfAbsent(id, s); });

        List<Map.Entry<UUID, Integer>> sorted = new ArrayList<>(all.entrySet());
        sorted.sort((a, b) -> b.getValue() - a.getValue());

        sender.sendMessage(ChatColor.GOLD + "=== " + ChatColor.BOLD + "Limit Levels" + ChatColor.RESET
                + ChatColor.GOLD + " ===");
        for (Map.Entry<UUID, Integer> e : sorted) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(e.getKey());
            String name = op.getName() != null ? op.getName() : e.getKey().toString().substring(0, 8);
            int lvl = e.getValue();
            ChatColor nameColor = op.isOnline() ? ChatColor.WHITE : ChatColor.DARK_GRAY;
            ChatColor lvlColor = lvl >= MAX_STREAK ? ChatColor.RED : lvl >= 7 ? ChatColor.GOLD
                    : lvl >= 4 ? ChatColor.YELLOW : lvl >= 1 ? ChatColor.GREEN : ChatColor.GRAY;
            sender.sendMessage(" " + nameColor + name + ChatColor.DARK_GRAY + " - " + lvlColor + lvl + "/" + MAX_STREAK
                    + (lvl >= MAX_STREAK ? " LIMIT BROKEN" : "") + (op.isOnline() ? "" : ChatColor.DARK_GRAY + " (offline)"));
        }
    }

    // ---------- Persistence ----------

    private void load() {
        if (!dataFile.exists()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(dataFile);
        for (String key : yml.getKeys(false)) {
            try {
                streaks.put(UUID.fromString(key), yml.getInt(key));
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private void save() {
        getDataFolder().mkdirs();
        YamlConfiguration yml = new YamlConfiguration();
        streaks.forEach((id, s) -> yml.set(id.toString(), s));
        try {
            yml.save(dataFile);
        } catch (IOException ex) {
            getLogger().warning("Could not save streaks: " + ex.getMessage());
        }
    }
}
