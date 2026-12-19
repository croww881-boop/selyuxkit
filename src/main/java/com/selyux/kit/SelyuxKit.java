package com.selyux.kit;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class SelyuxKit extends JavaPlugin implements Listener, TabExecutor {

    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.builder().character('&').hexColors().build();
    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9_+\\-]+");
    private static final List<String> SUBCOMMANDS =
            List.of("claim", "preview", "give", "reset", "create", "delete", "list", "reload");

    /** One kit as read from kits.yml. */
    private record Kit(String id, String displayName, String color, Material icon, int slot,
                       long cooldown, boolean requirePermission, String permission,
                       String description, String access, List<ItemStack> items) { }

    /** Holder that marks the main kit menu. */
    private static final class KitMenu implements InventoryHolder {
        private Inventory inventory;
        private final Map<Integer, String> slots = new LinkedHashMap<>();

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    /** Holder that marks a kit preview. */
    private static final class PreviewMenu implements InventoryHolder {
        private Inventory inventory;
        private int backSlot;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final Map<String, Kit> kits = new LinkedHashMap<>();
    private File kitsFile;
    private YamlConfiguration kitsCfg;
    private File dataFile;
    private YamlConfiguration data;

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onEnable() {
        saveDefaultConfig();
        kitsFile = new File(getDataFolder(), "kits.yml");
        if (!kitsFile.exists()) {
            saveResource("kits.yml", false);
        }
        dataFile = new File(getDataFolder(), "data.yml");
        loadAll();
        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("kit") != null) {
            getCommand("kit").setExecutor(this);
            getCommand("kit").setTabCompleter(this);
        }
        getLogger().info("Loaded " + kits.size() + " kits.");
    }

    @Override
    public void onDisable() {
        saveData();
    }

    private void loadAll() {
        reloadConfig();
        kitsCfg = YamlConfiguration.loadConfiguration(kitsFile);
        data = YamlConfiguration.loadConfiguration(dataFile);
        kits.clear();
        ConfigurationSection root = kitsCfg.getConfigurationSection("kits");
        if (root == null) {
            return;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) {
                continue;
            }
            Material icon = Material.matchMaterial(s.getString("icon", "CHEST"));
            if (icon == null) {
                getLogger().warning("Kit " + id + ": unknown icon, using CHEST.");
                icon = Material.CHEST;
            }
            String name = s.getString("display-name", id.toUpperCase(Locale.ROOT));
            List<ItemStack> items = parseItems(id, s.getList("items"));
            kits.put(id, new Kit(
                    id, name, s.getString("color", "&f"), icon,
                    s.getInt("slot", -1), s.getLong("cooldown", 86400L),
                    s.getBoolean("require-permission", true),
                    s.getString("permission", ""),
                    s.getString("description", ""),
                    s.getString("access", name),
                    items));
        }
    }

    private List<ItemStack> parseItems(String kitId, List<?> raw) {
        List<ItemStack> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (Object o : raw) {
            if (o instanceof ItemStack stack) {
                out.add(stack.clone());
            } else if (o instanceof String str) {
                String[] parts = str.trim().split("[: ]+");
                Material m = Material.matchMaterial(parts[0]);
                if (m == null || !m.isItem()) {
                    getLogger().warning("Kit " + kitId + ": unknown item '" + str + "'.");
                    continue;
                }
                int amount = 1;
                if (parts.length > 1) {
                    try {
                        amount = Math.max(1, Integer.parseInt(parts[1]));
                    } catch (NumberFormatException ex) {
                        getLogger().warning("Kit " + kitId + ": bad amount in '" + str + "'.");
                    }
                }
                out.add(new ItemStack(m, amount));
            }
        }
        return out;
    }

    private void saveData() {
        if (data == null) {
            return;
        }
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            getLogger().severe("Could not save data.yml: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ helpers

    private static Component color(String s) {
        return LEGACY.deserialize(s).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private void send(CommandSender to, String key, String... kv) {
        String text = getConfig().getString("messages." + key, key);
        text = replace(text, kv);
        to.sendMessage(LEGACY.deserialize(getConfig().getString("prefix", "") + text));
    }

    private static String replace(String text, String... kv) {
        for (int i = 0; i + 1 < kv.length; i += 2) {
            text = text.replace(kv[i], kv[i + 1]);
        }
        return text;
    }

    private void playSound(Player p, String key) {
        String s = getConfig().getString("sounds." + key, "");
        if (s != null && !s.isEmpty()) {
            p.playSound(p.getLocation(), s, 1f, 1f);
        }
    }

    private static String formatTime(long seconds) {
        if (seconds <= 0) {
            return "0s";
        }
        long d = seconds / 86400;
        long h = (seconds % 86400) / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append("d ");
        if (h > 0) sb.append(h).append("h ");
        if (m > 0) sb.append(m).append("m ");
        if (s > 0) sb.append(s).append("s ");
        return sb.toString().trim();
    }

    private String permissionOf(Kit k) {
        return k.permission().isEmpty() ? "selyuxkit.kit." + k.id() : k.permission();
    }

    private boolean hasAccess(Player p, Kit k) {
        return !k.requirePermission() || p.hasPermission(permissionOf(k)) || p.hasPermission("selyuxkit.kit.*");
    }

    private long remainingSeconds(Player p, Kit k) {
        long last = data.getLong("players." + p.getUniqueId() + "." + k.id(), 0L);
        if (last <= 0L) {
            return 0L;
        }
        long left = last + k.cooldown() * 1000L - System.currentTimeMillis();
        return left <= 0 ? 0L : (left + 999L) / 1000L;
    }

    private Kit findKit(String id) {
        if (id == null) {
            return null;
        }
        Kit k = kits.get(id);
        if (k != null) {
            return k;
        }
        for (Kit other : kits.values()) {
            if (other.id().equalsIgnoreCase(id)) {
                return other;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ menus

    private ItemStack iconFor(Player p, Kit k) {
        String state;
        long remaining = 0L;
        if (!hasAccess(p, k)) {
            state = "no-permission";
        } else {
            remaining = remainingSeconds(p, k);
            state = remaining > 0 ? "on-cooldown" : "available";
        }
        ItemStack item = new ItemStack(k.icon());
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        String[] kv = {
                "%kit%", k.displayName(), "%color%", k.color(), "%description%", k.description(),
                "%cooldown%", formatTime(k.cooldown()), "%access%", k.access(), "%time%", formatTime(remaining)
        };
        meta.displayName(color(replace(getConfig().getString("menu.item-name", "%color%&l%kit%"), kv)));
        List<Component> lore = new ArrayList<>();
        for (String line : getConfig().getStringList("menu.lore." + state)) {
            lore.add(color(replace(line, kv)));
        }
        meta.lore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        item.setItemMeta(meta);
        return item;
    }

    private void openMenu(Player p) {
        int rows = Math.max(1, Math.min(6, getConfig().getInt("menu.rows", 4)));
        KitMenu holder = new KitMenu();
        Inventory inv = Bukkit.createInventory(holder, rows * 9,
                LEGACY.deserialize(getConfig().getString("menu.title", "&8SelyuxKits")));
        holder.inventory = inv;
        for (Kit k : kits.values()) {
            if (k.slot() < 0 || k.slot() >= rows * 9) {
                continue;
            }
            inv.setItem(k.slot(), iconFor(p, k));
            holder.slots.put(k.slot(), k.id());
        }
        p.openInventory(inv);
    }

    private void openPreview(Player p, Kit k) {
        int size = Math.min(54, ((k.items().size() + 1 + 8) / 9) * 9);
        size = Math.max(9, size);
        PreviewMenu holder = new PreviewMenu();
        String title = replace(getConfig().getString("menu.preview-title", "&8Preview: %kit%"),
                "%kit%", k.displayName());
        Inventory inv = Bukkit.createInventory(holder, size, LEGACY.deserialize(title));
        holder.inventory = inv;
        holder.backSlot = size - 1;
        for (int i = 0; i < k.items().size() && i < size - 1; i++) {
            inv.setItem(i, k.items().get(i).clone());
        }
        ItemStack back = new ItemStack(Material.ARROW);
        ItemMeta meta = back.getItemMeta();
        if (meta != null) {
            meta.displayName(color("&7Go back"));
            back.setItemMeta(meta);
        }
        inv.setItem(holder.backSlot, back);
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------ claiming

    /** Returns true when the kit was handed over. */
    private boolean claim(Player p, Kit k, boolean force) {
        if (!force) {
            if (!hasAccess(p, k)) {
                send(p, "kit-no-access", "%kit%", k.displayName());
                playSound(p, "error");
                return false;
            }
            long remaining = remainingSeconds(p, k);
            if (remaining > 0) {
                send(p, "cooldown", "%time%", formatTime(remaining), "%kit%", k.displayName());
                playSound(p, "error");
                return false;
            }
        }
        List<ItemStack> give = new ArrayList<>();
        for (ItemStack it : k.items()) {
            give.add(it.clone());
        }
        boolean drop = getConfig().getBoolean("drop-if-full", false);
        if (!drop) {
            Inventory tmp = Bukkit.createInventory(null, 36);
            ItemStack[] current = p.getInventory().getStorageContents();
            for (int i = 0; i < current.length && i < 36; i++) {
                if (current[i] != null) {
                    tmp.setItem(i, current[i].clone());
                }
            }
            Map<Integer, ItemStack> left = tmp.addItem(cloneAll(give));
            if (!left.isEmpty()) {
                send(p, "no-space");
                playSound(p, "error");
                return false;
            }
        }
        Map<Integer, ItemStack> leftovers = p.getInventory().addItem(give.toArray(new ItemStack[0]));
        for (ItemStack rest : leftovers.values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), rest);
        }
        if (!force) {
            data.set("players." + p.getUniqueId() + "." + k.id(), System.currentTimeMillis());
            saveData();
        }
        playSound(p, "claim");
        send(p, force ? "received" : "claimed", "%kit%", k.displayName());
        return true;
    }

    private static ItemStack[] cloneAll(List<ItemStack> in) {
        ItemStack[] out = new ItemStack[in.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = in.get(i).clone();
        }
        return out;
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        InventoryHolder holder = e.getView().getTopInventory().getHolder();
        if (holder instanceof KitMenu menu) {
            e.setCancelled(true);
            if (!(e.getWhoClicked() instanceof Player p)) {
                return;
            }
            if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) {
                return;
            }
            String id = menu.slots.get(e.getSlot());
            Kit k = findKit(id);
            if (k == null) {
                return;
            }
            if (e.getClick() == ClickType.RIGHT || e.getClick() == ClickType.SHIFT_RIGHT) {
                playSound(p, "click");
                openPreview(p, k);
            } else if (e.getClick() == ClickType.LEFT || e.getClick() == ClickType.SHIFT_LEFT) {
                boolean ok = claim(p, k, false);
                if (ok) {
                    Bukkit.getScheduler().runTask(this, () -> openMenu(p));
                }
            }
        } else if (holder instanceof PreviewMenu preview) {
            e.setCancelled(true);
            if (e.getWhoClicked() instanceof Player p
                    && e.getClickedInventory() == e.getView().getTopInventory()
                    && e.getSlot() == preview.backSlot) {
                playSound(p, "click");
                Bukkit.getScheduler().runTask(this, () -> openMenu(p));
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        InventoryHolder holder = e.getView().getTopInventory().getHolder();
        if (holder instanceof KitMenu || holder instanceof PreviewMenu) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player p)) {
                send(sender, "only-player");
                return true;
            }
            if (!p.hasPermission("selyuxkit.use")) {
                send(p, "no-permission");
                return true;
            }
            if (kits.isEmpty()) {
                send(p, "no-kits");
                return true;
            }
            openMenu(p);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission("selyuxkit.admin");
        switch (sub) {
            case "claim", "preview" -> {
                if (!(sender instanceof Player p)) {
                    send(sender, "only-player");
                    return true;
                }
                if (!p.hasPermission("selyuxkit.use")) {
                    send(p, "no-permission");
                    return true;
                }
                if (args.length < 2) {
                    send(p, "usage", "%usage%", "/" + label + " " + sub + " <kit>");
                    return true;
                }
                Kit k = findKit(args[1]);
                if (k == null) {
                    send(p, "kit-not-found", "%kit%", args[1]);
                    return true;
                }
                if (sub.equals("claim")) {
                    claim(p, k, false);
                } else {
                    openPreview(p, k);
                }
            }
            case "give" -> {
                if (!admin) {
                    send(sender, "no-permission");
                    return true;
                }
                if (args.length < 3) {
                    send(sender, "usage", "%usage%", "/" + label + " give <kit> <player>");
                    return true;
                }
                Kit k = findKit(args[1]);
                if (k == null) {
                    send(sender, "kit-not-found", "%kit%", args[1]);
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    send(sender, "player-offline", "%player%", args[2]);
                    return true;
                }
                if (claim(target, k, true)) {
                    send(sender, "given", "%kit%", k.displayName(), "%player%", target.getName());
                }
            }
            case "reset" -> {
                if (!admin) {
                    send(sender, "no-permission");
                    return true;
                }
                if (args.length < 3) {
                    send(sender, "usage", "%usage%", "/" + label + " reset <kit|all> <player>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    send(sender, "player-offline", "%player%", args[2]);
                    return true;
                }
                UUID uuid = target.getUniqueId();
                if (args[1].equalsIgnoreCase("all")) {
                    data.set("players." + uuid, null);
                } else {
                    Kit k = findKit(args[1]);
                    if (k == null) {
                        send(sender, "kit-not-found", "%kit%", args[1]);
                        return true;
                    }
                    data.set("players." + uuid + "." + k.id(), null);
                }
                saveData();
                send(sender, "reset-done", "%kit%", args[1], "%player%", target.getName());
            }
            case "create" -> {
                if (!admin) {
                    send(sender, "no-permission");
                    return true;
                }
                if (!(sender instanceof Player p)) {
                    send(sender, "only-player");
                    return true;
                }
                if (args.length < 2) {
                    send(p, "usage", "%usage%", "/" + label + " create <id> [cooldownSeconds]");
                    return true;
                }
                createKit(p, args[1].toLowerCase(Locale.ROOT), args.length > 2 ? args[2] : null);
            }
            case "delete" -> {
                if (!admin) {
                    send(sender, "no-permission");
                    return true;
                }
                if (args.length < 2) {
                    send(sender, "usage", "%usage%", "/" + label + " delete <kit>");
                    return true;
                }
                Kit k = findKit(args[1]);
                if (k == null) {
                    send(sender, "kit-not-found", "%kit%", args[1]);
                    return true;
                }
                kitsCfg.set("kits." + k.id(), null);
                saveKitsFile();
                loadAll();
                send(sender, "deleted", "%kit%", k.displayName());
            }
            case "list" -> {
                if (kits.isEmpty()) {
                    send(sender, "no-kits");
                } else {
                    send(sender, "list", "%kits%", String.join(", ", kits.keySet()));
                }
            }
            case "reload" -> {
                if (!admin) {
                    send(sender, "no-permission");
                    return true;
                }
                loadAll();
                send(sender, "reloaded");
            }
            default -> send(sender, "usage", "%usage%", "/" + label + " [claim|preview|give|reset|create|delete|list|reload]");
        }
        return true;
    }

    private void createKit(Player p, String id, String cooldownArg) {
        if (!VALID_ID.matcher(id).matches()) {
            send(p, "invalid-id");
            return;
        }
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (it != null && it.getType() != Material.AIR) {
                items.add(it.clone());
            }
        }
        if (items.isEmpty()) {
            send(p, "empty-inventory");
            return;
        }
        String base = "kits." + id;
        boolean exists = kitsCfg.isConfigurationSection(base);
        if (!exists) {
            int rows = Math.max(1, Math.min(6, getConfig().getInt("menu.rows", 4)));
            Set<Integer> used = new HashSet<>();
            for (Kit k : kits.values()) {
                used.add(k.slot());
            }
            int slot = 0;
            while (slot < rows * 9 && used.contains(slot)) {
                slot++;
            }
            kitsCfg.set(base + ".display-name", id.toUpperCase(Locale.ROOT));
            kitsCfg.set(base + ".color", "&f");
            kitsCfg.set(base + ".icon", "SHULKER_BOX");
            kitsCfg.set(base + ".slot", slot >= rows * 9 ? -1 : slot);
            kitsCfg.set(base + ".cooldown", 86400L);
            kitsCfg.set(base + ".require-permission", true);
            kitsCfg.set(base + ".access", id.toUpperCase(Locale.ROOT));
            kitsCfg.set(base + ".description", "Edit this description in kits.yml");
        }
        if (cooldownArg != null) {
            try {
                kitsCfg.set(base + ".cooldown", Math.max(0L, Long.parseLong(cooldownArg)));
            } catch (NumberFormatException ex) {
                send(p, "usage", "%usage%", "/kit create <id> [cooldownSeconds]");
                return;
            }
        }
        kitsCfg.set(base + ".items", items);
        saveKitsFile();
        loadAll();
        send(p, "created", "%kit%", id, "%amount%", String.valueOf(items.size()));
    }

    private void saveKitsFile() {
        try {
            kitsCfg.save(kitsFile);
        } catch (IOException ex) {
            getLogger().severe("Could not save kits.yml: " + ex.getMessage());
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        boolean admin = sender.hasPermission("selyuxkit.admin");
        if (args.length == 1) {
            for (String s : SUBCOMMANDS) {
                boolean adminOnly = !(s.equals("claim") || s.equals("preview") || s.equals("list"));
                if ((!adminOnly || admin) && s.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    out.add(s);
                }
            }
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (List.of("claim", "preview", "give", "reset", "delete", "create").contains(sub)) {
                if (!sub.equals("claim") && !sub.equals("preview") && !admin) {
                    return out;
                }
                for (String id : kits.keySet()) {
                    if (id.startsWith(args[1].toLowerCase(Locale.ROOT))) {
                        out.add(id);
                    }
                }
                if (sub.equals("reset") && "all".startsWith(args[1].toLowerCase(Locale.ROOT))) {
                    out.add("all");
                }
            }
        } else if (args.length == 3 && admin) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("give") || sub.equals("reset")) {
                for (Player pl : Bukkit.getOnlinePlayers()) {
                    if (pl.getName().toLowerCase(Locale.ROOT).startsWith(args[2].toLowerCase(Locale.ROOT))) {
                        out.add(pl.getName());
                    }
                }
            }
        }
        return out;
    }
}
