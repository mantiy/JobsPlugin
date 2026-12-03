package ir.erfan.jobs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class JobsPlugin extends JavaPlugin {

    private Economy economy;
    private Menus menus;
    private File dataFile;
    private NamespacedKey itemKey;
    private final Map<UUID, PlayerData> data = new ConcurrentHashMap<>();
    private final Map<UUID, Long> abilityCooldowns = new HashMap<>();

    // ------------------------------------------------------------------
    // روشن / خاموش
    // ------------------------------------------------------------------
    @Override
    public void onEnable() {
        saveDefaultConfig();
        itemKey = new NamespacedKey(this, "job_item");

        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            getLogger().severe("اکونومی پیدا نشد. Vault و یه پلاگین اکونومی (مثل EssentialsX) لازمه.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        economy = rsp.getProvider();

        dataFile = new File(getDataFolder(), "data.yml");
        loadAll();

        menus = new Menus(this);
        getServer().getPluginManager().registerEvents(menus, this);
        getServer().getPluginManager().registerEvents(new JobListener(this), this);

        for (Player p : Bukkit.getOnlinePlayers()) updateDisplay(p);
    }

    @Override
    public void onDisable() {
        if (economy != null) {
            saveAll();
            for (Player p : Bukkit.getOnlinePlayers()) removeDisplay(p);
        }
    }

    public Menus menus() {
        return menus;
    }

    // ------------------------------------------------------------------
    // کامند /job
    // ------------------------------------------------------------------
    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (a.length > 0 && a[0].equalsIgnoreCase("reload")) {
            if (!s.hasPermission("jobs.admin")) {
                s.sendMessage(plain("دسترسی نداری.").color(NamedTextColor.RED));
                return true;
            }
            reloadConfig();
            for (Player p : Bukkit.getOnlinePlayers()) updateDisplay(p);
            s.sendMessage(plain("کانفیگ ریلود شد.").color(NamedTextColor.GREEN));
            return true;
        }
        if (!(s instanceof Player p)) {
            s.sendMessage("این کامند فقط برای بازیکنه.");
            return true;
        }
        if (a.length == 0) {
            menus.openChoose(p);
        } else if (a[0].equalsIgnoreCase("upgrade")) {
            // این کامند رو تو تنظیمات NPC به‌عنوان کامند پلیر بذار
            menus.openUpgrade(p);
        } else if (a[0].equalsIgnoreCase("item")) {
            PlayerData d = data(p.getUniqueId());
            if (d.job == null) {
                msg(p, "تو هنوز شغل نداری.", NamedTextColor.RED);
            } else if (!getConfig().getBoolean("item-protection.allow-reclaim", true)) {
                msg(p, "گرفتن دوباره‌ی آیتم غیرفعاله.", NamedTextColor.RED);
            } else if (hasJobItem(p)) {
                msg(p, "آیتم رو که داری.", NamedTextColor.YELLOW);
            } else {
                giveJobItem(p);
            }
        } else {
            msg(p, "استفاده: /job [upgrade|item]", NamedTextColor.YELLOW);
        }
        return true;
    }

    // ------------------------------------------------------------------
    // کمک‌تابع‌های پیام
    // ------------------------------------------------------------------
    public static Component plain(String s) {
        return Component.text(s).decoration(TextDecoration.ITALIC, false);
    }

    public void msg(Player p, String text, TextColor color) {
        p.sendMessage(plain(text).color(color));
    }

    // ------------------------------------------------------------------
    // دیتا
    // ------------------------------------------------------------------
    public PlayerData data(UUID id) {
        return data.computeIfAbsent(id, k -> new PlayerData());
    }

    private void loadAll() {
        data.clear();
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection players = y.getConfigurationSection("players");
        if (players == null) return;
        for (String id : players.getKeys(false)) {
            ConfigurationSection s = players.getConfigurationSection(id);
            if (s == null) continue;
            PlayerData d = new PlayerData();
            d.job = s.getString("job");
            d.xp = s.getInt("xp");
            d.age = s.getInt("age", 1);
            d.itemLevel = s.getInt("itemLevel", 1);
            d.lastChange = s.getLong("lastChange");
            d.readyNotified = s.getBoolean("readyNotified");
            d.dailyKills = s.getInt("dailyKills");
            d.dailyKillsDay = s.getString("dailyKillsDay", "");
            ConfigurationSection sk = s.getConfigurationSection("skills");
            if (sk != null) for (String k : sk.getKeys(false)) d.skills.put(k, sk.getInt(k));
            ConfigurationSection vi = s.getConfigurationSection("victims");
            if (vi != null) for (String k : vi.getKeys(false)) d.victims.put(k, vi.getLong(k));
            try {
                data.put(UUID.fromString(id), d);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public synchronized void saveAll() {
        YamlConfiguration y = new YamlConfiguration();
        long now = System.currentTimeMillis();
        long cd = getConfig().getLong("killer.same-victim-cooldown-hours", 24) * 3600000L;
        for (Map.Entry<UUID, PlayerData> e : data.entrySet()) {
            String p = "players." + e.getKey();
            PlayerData d = e.getValue();
            y.set(p + ".job", d.job);
            y.set(p + ".xp", d.xp);
            y.set(p + ".age", d.age);
            y.set(p + ".itemLevel", d.itemLevel);
            y.set(p + ".lastChange", d.lastChange);
            y.set(p + ".readyNotified", d.readyNotified);
            y.set(p + ".dailyKills", d.dailyKills);
            y.set(p + ".dailyKillsDay", d.dailyKillsDay);
            d.skills.forEach((k, v) -> y.set(p + ".skills." + k, v));
            d.victims.entrySet().removeIf(v -> now - v.getValue() > cd);
            d.victims.forEach((k, v) -> y.set(p + ".victims." + k, v));
        }
        try {
            getDataFolder().mkdirs();
            y.save(dataFile);
        } catch (IOException ex) {
            getLogger().warning("ذخیره‌ی data.yml ناموفق بود: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // کانفیگ شغل
    // ------------------------------------------------------------------
    /** همیشه یه سکشن برمی‌گردونه (اگه شغل تو کانفیگ نبود خالیه که ارور نده). */
    public ConfigurationSection job(String key) {
        ConfigurationSection s = key == null ? null : getConfig().getConfigurationSection("jobs." + key);
        return s != null ? s : new YamlConfiguration();
    }

    public TextColor ageColor(int age) {
        TextColor c = TextColor.fromHexString(getConfig().getString("ages.list." + age + ".color", "#FFFFFF"));
        return c != null ? c : NamedTextColor.WHITE;
    }

    // ------------------------------------------------------------------
    // پول و تجربه
    // ------------------------------------------------------------------
    public boolean charge(Player p, double amount) {
        if (amount <= 0) return true;
        if (!economy.has(p, amount)) {
            msg(p, "پولت کافی نیست. لازم: " + amount, NamedTextColor.RED);
            return false;
        }
        return economy.withdrawPlayer(p, amount).transactionSuccess();
    }

    /** پول یه کار رو (با ضریب اسکیل درآمد) میده، XP هم اضافه می‌کنه و افکت ایج رو فعال می‌کنه. */
    public void reward(Player p, double base) {
        PlayerData d = data(p.getUniqueId());
        if (d.job == null) return;
        double mult = 1 + d.skill("EARN_BOOST") * getConfig().getDouble("skills.EARN_BOOST.bonus-per-level", 0.10);
        double amount = Math.round(base * mult * 100.0) / 100.0;
        economy.depositPlayer(p, amount);
        p.sendActionBar(Component.text("+" + amount + " $", NamedTextColor.GREEN));
        addXp(p, job(d.job).getInt("xp-per-action", 1));
        applyAgeEffect(p);
    }

    public void addXp(Player p, double base) {
        PlayerData d = data(p.getUniqueId());
        double mult = 1 + d.skill("XP_BOOST") * getConfig().getDouble("skills.XP_BOOST.bonus-per-level", 0.10);
        d.xp += Math.max(1, (int) Math.round(base * mult));
        int next = d.age + 1;
        ConfigurationSection n = getConfig().getConfigurationSection("ages.list." + next);
        if (!d.readyNotified && n != null && d.xp >= n.getInt("required-xp")) {
            d.readyNotified = true;
            msg(p, "آماده‌ی ارتقا به ایج «" + n.getString("name") + "» هستی! برگرد اسپان پیش NPC.", NamedTextColor.GOLD);
        }
    }

    public void applyAgeEffect(Player p) {
        PlayerData d = data(p.getUniqueId());
        String s = getConfig().getString("ages.list." + d.age + ".effect");
        if (s == null || s.isBlank()) return;
        String[] parts = s.split(":");
        PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(parts[0].toLowerCase()));
        if (type == null) return;
        int amp = 0;
        if (parts.length > 1) {
            try {
                amp = Integer.parseInt(parts[1]);
            } catch (NumberFormatException ignored) {
            }
        }
        int ticks = getConfig().getInt("ages.effect-duration-seconds", 30) * 20;
        p.addPotionEffect(new PotionEffect(type, ticks, amp, true, false, true));
    }

    // ------------------------------------------------------------------
    // کولداون قدرت آیتم
    // ------------------------------------------------------------------
    public boolean tryUseAbility(Player p) {
        long now = System.currentTimeMillis();
        Long until = abilityCooldowns.get(p.getUniqueId());
        if (until != null && until > now) {
            p.sendActionBar(Component.text("کولداون: " + ((until - now) / 1000 + 1) + " ثانیه", NamedTextColor.RED));
            return false;
        }
        PlayerData d = data(p.getUniqueId());
        int base = getConfig().getInt("abilities.base-cooldown-seconds", 30);
        int reduce = d.skill("ABILITY_COOLDOWN") * getConfig().getInt("skills.ABILITY_COOLDOWN.reduce-seconds-per-level", 4);
        abilityCooldowns.put(p.getUniqueId(), now + Math.max(3, base - reduce) * 1000L);
        return true;
    }

    // ------------------------------------------------------------------
    // شغل و آیتم مخصوص
    // ------------------------------------------------------------------
    public void setJob(Player p, String key) {
        PlayerData d = data(p.getUniqueId());
        boolean first = d.job == null;
        removeJobItems(p);
        d.job = key;
        d.xp = 0;
        d.age = 1;
        d.itemLevel = 1;
        d.skills.clear();
        d.readyNotified = false;
        if (!first) d.lastChange = System.currentTimeMillis();
        giveJobItem(p);
        updateDisplay(p);
        msg(p, "شغلت شد «" + job(key).getString("name", key) + "». آیتم مخصوصت رو تو اینونتوری داری.", NamedTextColor.GREEN);
        saveAll();
    }

    public ItemStack buildJobItem(String jobKey, int level) {
        ConfigurationSection s = job(jobKey).getConfigurationSection("special-item");
        if (s == null) s = new YamlConfiguration();
        Material m = Material.matchMaterial(s.getString("material", "STICK"));
        ItemStack it = new ItemStack(m != null ? m : Material.STICK);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(plain(s.getString("name", jobKey)).color(NamedTextColor.GOLD));
        List<Component> lore = new ArrayList<>();
        for (String line : s.getStringList("lore")) lore.add(plain(line).color(NamedTextColor.GRAY));
        lore.add(plain("لول: " + level).color(NamedTextColor.YELLOW));
        meta.lore(lore);
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, jobKey);
        it.setItemMeta(meta);
        return it;
    }

    /** اگه آیتم، آیتم مخصوص یه شغل باشه کلید شغل رو برمی‌گردونه، وگرنه null. */
    public String jobOfItem(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
    }

    public boolean hasJobItem(Player p) {
        for (ItemStack it : p.getInventory().getContents()) {
            if (jobOfItem(it) != null) return true;
        }
        return false;
    }

    public void removeJobItems(Player p) {
        ItemStack[] contents = p.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            if (jobOfItem(contents[i]) != null) p.getInventory().setItem(i, null);
        }
    }

    public void giveJobItem(Player p) {
        PlayerData d = data(p.getUniqueId());
        if (d.job == null) return;
        Map<Integer, ItemStack> left = p.getInventory().addItem(buildJobItem(d.job, d.itemLevel));
        if (!left.isEmpty()) {
            msg(p, "اینونتوریت پر بود. جا باز کن و بزن /job item", NamedTextColor.RED);
        }
    }

    // ------------------------------------------------------------------
    // آیکون بالای سر / تب / چت
    // ------------------------------------------------------------------
    private String teamName(Player p) {
        return "j" + p.getUniqueId().toString().replace("-", "").substring(0, 15);
    }

    public Component iconComponent(Player p) {
        PlayerData d = data(p.getUniqueId());
        String icon = job(d.job).getString("icon", "");
        TextColor color = getConfig().getBoolean("display.color-by-age", true) ? ageColor(d.age) : NamedTextColor.WHITE;
        return Component.text(icon).color(color);
    }

    /** آیکون رو با پیشوند تیم اسکوربورد کنار اسم می‌ذاره، پس هم بالای سر و هم تب رو می‌گیره. */
    public void updateDisplay(Player p) {
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        String name = teamName(p);
        PlayerData d = data(p.getUniqueId());
        boolean show = d.job != null
                && (getConfig().getBoolean("display.show-above-head", true)
                || getConfig().getBoolean("display.show-in-tab", true));
        Team t = board.getTeam(name);
        if (!show) {
            if (t != null) t.unregister();
            return;
        }
        if (t == null) t = board.registerNewTeam(name);
        t.prefix(iconComponent(p).append(Component.text(" ")));
        if (!t.hasEntry(p.getName())) t.addEntry(p.getName());
    }

    public void removeDisplay(Player p) {
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        Team t = board.getTeam(teamName(p));
        if (t != null) t.unregister();
    }
}
