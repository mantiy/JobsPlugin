package ir.erfan.jobs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/** منوی انتخاب شغل (چست دوبل) و منوی آپگرید NPC. */
public class Menus implements Listener {

    public enum Type { CHOOSE, UPGRADE }

    public static class Holder implements InventoryHolder {
        public final Type type;
        private Inventory inv;

        public Holder(Type type) {
            this.type = type;
        }

        public void set(Inventory inv) {
            this.inv = inv;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final int[] JOB_SLOTS = {10, 12, 14, 16, 19, 21, 23, 25, 28, 30, 32, 34};

    private final JobsPlugin plugin;
    private final NamespacedKey actionKey;

    public Menus(JobsPlugin plugin) {
        this.plugin = plugin;
        this.actionKey = new NamespacedKey(plugin, "menu_action");
    }

    // ------------------------------------------------------------------
    // کمک‌تابع‌ها
    // ------------------------------------------------------------------
    private Component line(String s, NamedTextColor c) {
        return JobsPlugin.plain(s).color(c);
    }

    private ItemStack item(Material m, String name, List<Component> lore, String action) {
        ItemStack it = new ItemStack(m != null ? m : Material.STONE);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(JobsPlugin.plain(name).color(NamedTextColor.GOLD));
        if (!lore.isEmpty()) meta.lore(lore);
        if (action != null) meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
        it.setItemMeta(meta);
        return it;
    }

    private void fill(Inventory inv) {
        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = filler.getItemMeta();
        meta.displayName(JobsPlugin.plain(" "));
        filler.setItemMeta(meta);
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler);
    }

    // ------------------------------------------------------------------
    // منوی انتخاب شغل
    // ------------------------------------------------------------------
    public void openChoose(Player p) {
        int size = plugin.getConfig().getInt("general.menu-size", 54);
        Holder h = new Holder(Type.CHOOSE);
        Inventory inv = Bukkit.createInventory(h, size,
                Component.text(plugin.getConfig().getString("general.menu-title", "انتخاب شغل")));
        h.set(inv);
        fill(inv);

        PlayerData d = plugin.data(p.getUniqueId());
        ConfigurationSection jobs = plugin.getConfig().getConfigurationSection("jobs");
        if (jobs != null) {
            int i = 0;
            for (String key : jobs.getKeys(false)) {
                if (i >= JOB_SLOTS.length || JOB_SLOTS[i] >= size) break;
                ConfigurationSection j = jobs.getConfigurationSection(key);
                if (j == null) continue;
                List<Component> lore = new ArrayList<>();
                lore.add(line("آیتم مخصوص: " + j.getString("special-item.name", ""), NamedTextColor.YELLOW));
                for (String l : j.getStringList("special-item.lore")) lore.add(line(l, NamedTextColor.GRAY));
                if (key.equals(d.job)) {
                    lore.add(line("شغل فعلی تو", NamedTextColor.GREEN));
                } else if (d.job != null) {
                    lore.add(line("هزینه‌ی عوض کردن: " + plugin.getConfig().getDouble("change-job.price", 1000), NamedTextColor.RED));
                } else {
                    lore.add(line("کلیک کن تا انتخاب بشه", NamedTextColor.GREEN));
                }
                inv.setItem(JOB_SLOTS[i++], item(Material.matchMaterial(j.getString("menu-icon", "STONE")),
                        j.getString("name", key), lore, key));
            }
        }
        p.openInventory(inv);
    }

    private void choose(Player p, String key) {
        PlayerData d = plugin.data(p.getUniqueId());
        if (key.equals(d.job)) {
            plugin.msg(p, "این شغل رو الان داری.", NamedTextColor.YELLOW);
            return;
        }
        if (d.job != null) {
            long cd = plugin.getConfig().getLong("change-job.cooldown-hours", 24) * 3600000L;
            long left = d.lastChange + cd - System.currentTimeMillis();
            if (left > 0) {
                plugin.msg(p, "تا " + (left / 60000 + 1) + " دقیقه‌ی دیگه نمی‌تونی شغلت رو عوض کنی.", NamedTextColor.RED);
                return;
            }
            if (!plugin.charge(p, plugin.getConfig().getDouble("change-job.price", 1000))) return;
        }
        plugin.setJob(p, key);
        p.closeInventory();
    }

    // ------------------------------------------------------------------
    // منوی آپگرید (NPC)
    // ------------------------------------------------------------------
    public void openUpgrade(Player p) {
        PlayerData d = plugin.data(p.getUniqueId());
        if (d.job == null) {
            plugin.msg(p, "اول باید یه شغل انتخاب کنی.", NamedTextColor.RED);
            openChoose(p);
            return;
        }
        var cfg = plugin.getConfig();
        Holder h = new Holder(Type.UPGRADE);
        Inventory inv = Bukkit.createInventory(h, 36, Component.text("آپگرید شغل"));
        h.set(inv);
        fill(inv);

        // آپگرید آیتم
        int cap = cfg.getInt("ages.list." + d.age + ".item-max-level", 1);
        List<Component> l1 = new ArrayList<>();
        l1.add(line("لول فعلی: " + d.itemLevel + " از " + cap, NamedTextColor.YELLOW));
        if (d.itemLevel >= cap) {
            l1.add(line("برای لول بیشتر باید ایجت رو ارتقا بدی", NamedTextColor.RED));
        } else {
            l1.add(line("قیمت: " + cfg.getDouble("item-upgrade.price-per-level", 500) * d.itemLevel, NamedTextColor.GREEN));
        }
        inv.setItem(10, item(Material.ANVIL, "آپگرید آیتم مخصوص", l1, "ITEM"));

        // ارتقای ایج
        int next = d.age + 1;
        ConfigurationSection n = cfg.getConfigurationSection("ages.list." + next);
        List<Component> l2 = new ArrayList<>();
        if (n != null) {
            l2.add(line("ایج بعدی: " + n.getString("name"), NamedTextColor.YELLOW));
            l2.add(line("XP لازم: " + n.getInt("required-xp") + " (تو: " + d.xp + ")", NamedTextColor.GRAY));
            l2.add(line("قیمت: " + n.getDouble("upgrade-price"), NamedTextColor.GREEN));
        } else {
            l2.add(line("به بالاترین ایج رسیدی", NamedTextColor.GOLD));
        }
        inv.setItem(12, item(Material.EXPERIENCE_BOTTLE, "ارتقای ایج", l2, "AGE"));

        // اسکیل‌ها
        ConfigurationSection skills = cfg.getConfigurationSection("skills");
        Material[] icons = {Material.EMERALD, Material.CLOCK, Material.ENCHANTED_BOOK, Material.BOOK, Material.NAME_TAG};
        if (skills != null) {
            int slot = 14, idx = 0;
            for (String id : skills.getKeys(false)) {
                if (slot > 17) break;
                ConfigurationSection s = skills.getConfigurationSection(id);
                if (s == null) continue;
                int lvl = d.skill(id), max = s.getInt("max-level", 5);
                List<Component> lore = new ArrayList<>();
                lore.add(line("لول: " + lvl + " از " + max, NamedTextColor.YELLOW));
                if (lvl >= max) lore.add(line("به حداکثر رسیده", NamedTextColor.GOLD));
                else lore.add(line("قیمت: " + s.getDouble("price-per-level", 300) * (lvl + 1), NamedTextColor.GREEN));
                inv.setItem(slot++, item(icons[Math.min(idx++, icons.length - 1)], s.getString("name", id), lore, "SKILL:" + id));
            }
        }

        // اطلاعات
        List<Component> info = new ArrayList<>();
        info.add(line("ایج: " + cfg.getString("ages.list." + d.age + ".name", String.valueOf(d.age)), NamedTextColor.YELLOW));
        info.add(line("XP: " + d.xp, NamedTextColor.GRAY));
        inv.setItem(31, item(Material.matchMaterial(plugin.job(d.job).getString("menu-icon", "BOOK")),
                plugin.job(d.job).getString("name", d.job), info, null));

        p.openInventory(inv);
    }

    private void upgrade(Player p, String action) {
        PlayerData d = plugin.data(p.getUniqueId());
        var cfg = plugin.getConfig();
        if (d.job == null) return;

        if (action.equals("ITEM")) {
            int cap = cfg.getInt("ages.list." + d.age + ".item-max-level", 1);
            if (d.itemLevel >= cap) {
                plugin.msg(p, "برای لول بیشتر آیتم، اول ایجت رو ارتقا بده.", NamedTextColor.RED);
                return;
            }
            if (!plugin.charge(p, cfg.getDouble("item-upgrade.price-per-level", 500) * d.itemLevel)) return;
            d.itemLevel++;
            plugin.removeJobItems(p);
            plugin.giveJobItem(p);
            plugin.msg(p, "آیتمت شد لول " + d.itemLevel + ".", NamedTextColor.GREEN);

        } else if (action.equals("AGE")) {
            int next = d.age + 1;
            ConfigurationSection n = cfg.getConfigurationSection("ages.list." + next);
            if (n == null) {
                plugin.msg(p, "تو به بالاترین ایج رسیدی.", NamedTextColor.GOLD);
                return;
            }
            int need = n.getInt("required-xp");
            if (d.xp < need) {
                plugin.msg(p, "XP کافی نداری: " + d.xp + " از " + need, NamedTextColor.RED);
                return;
            }
            if (!plugin.charge(p, n.getDouble("upgrade-price"))) return;
            d.age = next;
            d.readyNotified = false;
            plugin.updateDisplay(p);
            p.showTitle(Title.title(
                    Component.text(n.getString("name", "")).color(plugin.ageColor(next)),
                    Component.text("ایج جدید!", NamedTextColor.GOLD)));

        } else if (action.startsWith("SKILL:")) {
            String id = action.substring(6);
            ConfigurationSection s = cfg.getConfigurationSection("skills." + id);
            if (s == null) return;
            int lvl = d.skill(id);
            if (lvl >= s.getInt("max-level", 5)) {
                plugin.msg(p, "این اسکیل به حداکثر رسیده.", NamedTextColor.YELLOW);
                return;
            }
            if (!plugin.charge(p, s.getDouble("price-per-level", 300) * (lvl + 1))) return;
            d.skills.put(id, lvl + 1);
            plugin.msg(p, s.getString("name", id) + " شد لول " + (lvl + 1) + ".", NamedTextColor.GREEN);
        }
        plugin.saveAll();
        openUpgrade(p);
    }

    // ------------------------------------------------------------------
    // رویدادها
    // ------------------------------------------------------------------
    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        ItemStack it = e.getCurrentItem();
        if (it == null || !it.hasItemMeta()) return;
        String action = it.getItemMeta().getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
        if (action == null) return;
        if (h.type == Type.CHOOSE) choose(p, action);
        else upgrade(p, action);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    /** تا وقتی شغل نداره، اگه منو رو ببنده دوباره باز می‌شه. */
    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h) || h.type != Type.CHOOSE) return;
        if (!(e.getPlayer() instanceof Player p)) return;
        if (!plugin.getConfig().getBoolean("general.force-choose-job", true)) return;
        if (plugin.data(p.getUniqueId()).job != null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || plugin.data(p.getUniqueId()).job != null) return;
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Holder) return;
            openChoose(p);
        }, 5L);
    }
}
