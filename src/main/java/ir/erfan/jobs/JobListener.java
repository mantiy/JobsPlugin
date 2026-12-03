package ir.erfan.jobs;

import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class JobListener implements Listener {

    private static final Set<Material> CROPS = EnumSet.of(
            Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS, Material.NETHER_WART);

    private final JobsPlugin plugin;
    /** بلوک‌هایی که بازیکن خودش گذاشته، تا با گذاشتن و شکستن پول نگیره. */
    private final Set<String> placed = new HashSet<>();

    public JobListener(JobsPlugin plugin) {
        this.plugin = plugin;
    }

    private static String key(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    private String abilityOf(String jobKey) {
        return plugin.job(jobKey).getString("special-item.ability", "");
    }

    // ------------------------------------------------------------------
    // جوین / خروج / ریسپاون
    // ------------------------------------------------------------------
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data(p.getUniqueId());
        plugin.updateDisplay(p);
        if (d.job == null && plugin.getConfig().getBoolean("general.open-menu-on-first-join", true)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && plugin.data(p.getUniqueId()).job == null) plugin.menus().openChoose(p);
            }, 20L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.removeDisplay(e.getPlayer());
        plugin.saveAll();
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && plugin.data(p.getUniqueId()).job != null && !plugin.hasJobItem(p)) {
                plugin.giveJobItem(p);
            }
        }, 2L);
    }

    // ------------------------------------------------------------------
    // گرفتن پول: شکستن بلاک
    // ------------------------------------------------------------------
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (placed.size() > 20000) placed.clear();
        placed.add(key(e.getBlock()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data(p.getUniqueId());
        if (d.job == null) return;
        Block b = e.getBlock();
        double base = plugin.job(d.job).getDouble("break-rewards." + b.getType().name(), -1);
        if (base < 0) return;
        if (b.getBlockData() instanceof Ageable a) {
            if (a.getAge() < a.getMaximumAge()) return; // محصول نرسیده پول نداره
        } else if (placed.remove(key(b))) {
            return; // خودش گذاشته
        }
        plugin.reward(p, base);
    }

    // ------------------------------------------------------------------
    // گرفتن پول: کشتن موجودات و بازیکن‌ها
    // ------------------------------------------------------------------
    @EventHandler(ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof Player) return;
        Player k = e.getEntity().getKiller();
        if (k == null) return;
        PlayerData d = plugin.data(k.getUniqueId());
        if (d.job == null) return;
        double base = plugin.job(d.job).getDouble("kill-rewards." + e.getEntityType().name(), -1);
        if (base < 0) return;
        plugin.reward(k, base);
        // قدرت تبر قصاب: دراپ دو برابر
        if ("DOUBLE_DROPS".equals(abilityOf(d.job))
                && d.job.equals(plugin.jobOfItem(k.getInventory().getItemInMainHand()))) {
            List<ItemStack> extra = new ArrayList<>();
            for (ItemStack i : e.getDrops()) extra.add(i.clone());
            e.getDrops().addAll(extra);
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        // آیتم مخصوص دراپ نشه که نیفته دست بقیه
        if (!plugin.getConfig().getBoolean("item-protection.drop-on-death", false)) {
            e.getDrops().removeIf(i -> plugin.jobOfItem(i) != null);
        }

        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;
        PlayerData d = plugin.data(killer.getUniqueId());
        if (d.job == null || !plugin.job(d.job).contains("player-kill-reward")) return;

        long now = System.currentTimeMillis();
        String today = LocalDate.now().toString();
        if (!today.equals(d.dailyKillsDay)) {
            d.dailyKillsDay = today;
            d.dailyKills = 0;
        }
        long cd = plugin.getConfig().getLong("killer.same-victim-cooldown-hours", 24) * 3600000L;
        String vid = victim.getUniqueId().toString();
        Long last = d.victims.get(vid);
        if (last != null && now - last < cd) {
            plugin.msg(killer, "این بازیکن رو تازه کشتی، پولی نمی‌گیری.", NamedTextColor.RED);
            return;
        }
        if (d.dailyKills >= plugin.getConfig().getInt("killer.daily-paid-kill-limit", 10)) {
            plugin.msg(killer, "به سقف کشتن پولی امروز رسیدی.", NamedTextColor.RED);
            return;
        }
        d.victims.put(vid, now);
        d.dailyKills++;
        plugin.reward(killer, plugin.job(d.job).getDouble("player-kill-reward", 0));
    }

    // ------------------------------------------------------------------
    // ماهیگیری
    // ------------------------------------------------------------------
    @EventHandler
    public void onFish(PlayerFishEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data(p.getUniqueId());
        if (d.job == null) return;

        if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH) {
            double base = plugin.job(d.job).getDouble("fish-reward", -1);
            if (base > 0) plugin.reward(p, base);
        } else if (e.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && e.getCaught() instanceof Player target) {
            if ("PULL_PLAYER".equals(abilityOf(d.job))
                    && d.job.equals(plugin.jobOfItem(p.getInventory().getItemInMainHand()))
                    && plugin.tryUseAbility(p)) {
                Vector v = p.getLocation().toVector().subtract(target.getLocation().toVector()).normalize()
                        .multiply(1.0 + 0.1 * d.itemLevel);
                v.setY(0.4);
                target.setVelocity(v);
            }
        }
    }

    // ------------------------------------------------------------------
    // قدرت آیتم مخصوص (کلیک راست)
    // ------------------------------------------------------------------
    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action act = e.getAction();
        if (act != Action.RIGHT_CLICK_BLOCK && act != Action.RIGHT_CLICK_AIR) return;

        String itemJob = plugin.jobOfItem(e.getItem());
        if (itemJob == null) return;
        Player p = e.getPlayer();
        PlayerData d = plugin.data(p.getUniqueId());
        if (!itemJob.equals(d.job)) {
            plugin.msg(p, "این آیتم برای شغل تو نیست.", NamedTextColor.RED);
            return;
        }

        Block clicked = e.getClickedBlock();
        boolean interactable = clicked != null && clicked.getType().isInteractable();
        int level = d.itemLevel;

        switch (abilityOf(d.job)) {
            case "DASH" -> {
                if (interactable) return;
                if (plugin.tryUseAbility(p)) dash(p, level);
                e.setCancelled(true);
            }
            case "HEAL_NEARBY" -> {
                if (interactable) return;
                if (plugin.tryUseAbility(p)) heal(p, d, level);
                e.setCancelled(true);
            }
            case "BREAK_3X3" -> {
                if (clicked == null || interactable) return;
                if (plugin.tryUseAbility(p)) break3x3(p, clicked, e.getBlockFace());
                e.setCancelled(true);
            }
            case "FELL_TREE" -> {
                if (clicked == null || !Tag.LOGS.isTagged(clicked.getType())) return;
                if (plugin.tryUseAbility(p)) fell(p, clicked, level);
                e.setCancelled(true);
            }
            case "HARVEST_AREA" -> {
                if (clicked == null) return;
                if (clicked.getType() != Material.FARMLAND && !CROPS.contains(clicked.getType())) return;
                if (plugin.tryUseAbility(p)) harvest(p, clicked, level);
                e.setCancelled(true);
            }
            default -> { /* قدرت‌های خودکار (دراپ دوبل، کشیدن با قلاب) */ }
        }
    }

    /** شکستن بلاک با ایونت، که پلاگین‌های محافظت (WorldGuard و...) هم بتونن جلوشو بگیرن. */
    private boolean breakBlock(Player p, Block t, ItemStack tool) {
        if (t.isEmpty() || t.isLiquid() || t.getType().getHardness() < 0) return false;
        BlockBreakEvent ev = new BlockBreakEvent(t, p);
        Bukkit.getPluginManager().callEvent(ev);
        if (ev.isCancelled()) return false;
        t.breakNaturally(tool);
        return true;
    }

    private void dash(Player p, int level) {
        Vector v = p.getLocation().getDirection().normalize().multiply(1.5 + 0.1 * level);
        v.setY(Math.max(v.getY(), 0.25));
        p.setVelocity(v);
    }

    private void heal(Player p, PlayerData d, int level) {
        double amount = 4 + level;
        int healed = 0;
        for (Entity en : p.getNearbyEntities(6, 6, 6)) {
            if (!(en instanceof Player t)) continue;
            AttributeInstance ai = t.getAttribute(Attribute.MAX_HEALTH);
            double max = ai != null ? ai.getValue() : 20.0;
            if (t.getHealth() >= max) continue;
            t.setHealth(Math.min(max, t.getHealth() + amount));
            t.sendActionBar(Component.text("شفا گرفتی", NamedTextColor.GREEN));
            healed++;
        }
        if (healed > 0) plugin.reward(p, plugin.job(d.job).getDouble("heal-reward", 0) * healed);
    }

    private void break3x3(Player p, Block center, BlockFace face) {
        ItemStack tool = p.getInventory().getItemInMainHand();
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    boolean skip;
                    if (face == BlockFace.UP || face == BlockFace.DOWN) skip = y != 0;
                    else if (face == BlockFace.NORTH || face == BlockFace.SOUTH) skip = z != 0;
                    else skip = x != 0;
                    if (skip) continue;
                    breakBlock(p, center.getRelative(x, y, z), tool);
                }
            }
        }
    }

    private void fell(Player p, Block start, int level) {
        int max = 40 + 20 * level;
        ItemStack tool = p.getInventory().getItemInMainHand();
        Deque<Block> queue = new ArrayDeque<>();
        Set<Block> seen = new HashSet<>();
        queue.add(start);
        seen.add(start);
        int count = 0;
        while (!queue.isEmpty() && count < max) {
            Block b = queue.poll();
            if (breakBlock(p, b, tool)) count++;
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        Block n = b.getRelative(x, y, z);
                        if (Tag.LOGS.isTagged(n.getType()) && seen.add(n)) queue.add(n);
                    }
                }
            }
        }
    }

    private void harvest(Player p, Block center, int level) {
        int r = 2 + level / 4;
        ItemStack tool = p.getInventory().getItemInMainHand();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                for (int y = 0; y <= 1; y++) {
                    Block t = center.getRelative(x, y, z);
                    if (!CROPS.contains(t.getType())) continue;
                    if (!(t.getBlockData() instanceof Ageable a) || a.getAge() < a.getMaximumAge()) continue;
                    Material m = t.getType();
                    if (!breakBlock(p, t, tool)) continue;
                    t.setType(m); // کاشت دوباره
                    if (t.getBlockData() instanceof Ageable na) {
                        na.setAge(0);
                        t.setBlockData(na);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // محافظت از آیتم مخصوص
    // ------------------------------------------------------------------
    private boolean special(ItemStack it) {
        return plugin.jobOfItem(it) != null;
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (plugin.getConfig().getBoolean("item-protection.prevent-drop-by-hand", true)
                && special(e.getItemDrop().getItemStack())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!plugin.getConfig().getBoolean("item-protection.prevent-moving-to-chest", true)) return;
        if (e.getView().getTopInventory().getHolder() instanceof Menus.Holder) return;
        if (e.getView().getTopInventory().getType() == InventoryType.CRAFTING) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;

        boolean inTop = e.getClickedInventory() == e.getView().getTopInventory();
        boolean block = false;
        if (inTop && special(e.getCursor())) block = true;
        if (e.getClick().isShiftClick() && special(e.getCurrentItem())) block = true;
        if (inTop && e.getClick() == ClickType.NUMBER_KEY && e.getHotbarButton() >= 0
                && special(p.getInventory().getItem(e.getHotbarButton()))) block = true;
        if (block) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (!plugin.getConfig().getBoolean("item-protection.prevent-moving-to-chest", true)) return;
        if (e.getView().getTopInventory().getType() == InventoryType.CRAFTING) return;
        if (!special(e.getOldCursor())) return;
        int topSize = e.getView().getTopInventory().getSize();
        for (int slot : e.getRawSlots()) {
            if (slot < topSize) {
                e.setCancelled(true);
                return;
            }
        }
    }

    // ------------------------------------------------------------------
    // چت: آیکون شغل کنار اسم
    // ------------------------------------------------------------------
    @EventHandler
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data(p.getUniqueId());
        if (d.job == null || !plugin.getConfig().getBoolean("display.show-in-chat", true)) return;
        Component prefix = plugin.iconComponent(p).append(Component.text(" "));
        e.renderer(ChatRenderer.viewerUnaware((source, name, msg) ->
                prefix.append(name).append(Component.text(": ")).append(msg)));
    }
}
