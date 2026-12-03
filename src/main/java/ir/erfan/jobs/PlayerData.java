package ir.erfan.jobs;

import java.util.HashMap;
import java.util.Map;

/** اطلاعات ذخیره‌شده‌ی هر بازیکن. */
public class PlayerData {
    public String job;                 // کلید شغل (مثلا MINER). null یعنی هنوز شغل انتخاب نکرده
    public int xp;                     // تجربه‌ی شغل
    public int age = 1;                // ایج فعلی (۱ تا ۸)
    public int itemLevel = 1;          // لول آیتم مخصوص
    public long lastChange;            // آخرین باری که شغلش رو عوض کرده
    public boolean readyNotified;      // پیام «آماده‌ی ارتقایی» یک بار داده شده؟

    public int dailyKills;             // تعداد کشتن پولی امروز (کیلر)
    public String dailyKillsDay = "";  // تاریخ شمارنده‌ی بالا

    public final Map<String, Integer> skills = new HashMap<>(); // لول اسکیل‌ها
    public final Map<String, Long> victims = new HashMap<>();   // قربانی -> زمان آخرین کشتن پولی

    public int skill(String id) {
        return skills.getOrDefault(id, 0);
    }
}
