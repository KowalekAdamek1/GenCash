package pl.gencash;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

/** GenCash - podstawowy serwer generatorów kasy (po polsku). */
public final class GenCashPlugin extends JavaPlugin implements CommandExecutor, TabCompleter {

    // ------------------------------------------------------------------ modele

    public record Tier(int level, String name, Material block, long income, long price, long upgrade) {}
    public record Rank(int level, String name, String prefix, long cost, double mult, int bonusLimit) {}
    public record HoeLvl(int level, String name, Material mat, int bonus, long cost) {}
    public record BrushLvl(int level, String name, int radius, long cost) {}

    public static final class Gen {
        public final String world;
        public final int x, y, z;
        public UUID owner;
        public int level;
        public long stored;

        Gen(String world, int x, int y, int z, UUID owner, int level, long stored) {
            this.world = world; this.x = x; this.y = y; this.z = z;
            this.owner = owner; this.level = level; this.stored = stored;
        }
    }

    public static final class PD {
        public long bal;
        public int rank = 1;
        public int hoe = 1;
        public int brush = 1;
        public String name = "";
    }

    // ------------------------------------------------------------------ stan

    private final MiniMessage mm = MiniMessage.miniMessage();
    public final TreeMap<Integer, Tier> tiers = new TreeMap<>();
    public final TreeMap<Integer, Rank> ranks = new TreeMap<>();
    public final TreeMap<Integer, HoeLvl> hoes = new TreeMap<>();
    public final TreeMap<Integer, BrushLvl> brushes = new TreeMap<>();
    private final Map<String, Gen> gens = new HashMap<>();
    private final Map<UUID, PD> players = new HashMap<>();
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Map<UUID, Long> brushUse = new HashMap<>();

    private NamespacedKey levelKey;
    private NamespacedKey toolKey;
    private File dataFile;
    private YamlConfiguration data;
    private String genWorld;
    private String spawnStr;

    // ------------------------------------------------------------------ cykl życia

    @Override
    public void onEnable() {
        saveDefaultConfig();
        levelKey = new NamespacedKey(this, "poziom");
        toolKey = new NamespacedKey(this, "narzedzie");
        dataFile = new File(getDataFolder(), "dane.yml");
        loadConfigTables();
        loadData();

        getServer().getPluginManager().registerEvents(new Listeners(this), this);
        for (String c : new String[] { "gencash", "kasa", "portfel", "sklep", "ranga", "motyka", "brush", "pay", "spawn", "top" }) {
            if (getCommand(c) != null) {
                getCommand(c).setExecutor(this);
                getCommand(c).setTabCompleter(this);
            }
        }

        long period = Math.max(1, getConfig().getInt("interwal-sekundy", 5)) * 20L;
        getServer().getScheduler().runTaskTimer(this, this::tick, period, period);
        getServer().getScheduler().runTaskTimer(this, this::saveData, 20L * 300, 20L * 300);
        getServer().getScheduler().runTaskTimer(this, this::updateBoards, 40L, 40L);
        getLogger().info("GenCash wlaczony. Generatorow: " + gens.size());
    }

    @Override
    public void onDisable() {
        saveData();
    }

    // ------------------------------------------------------------------ konfiguracja

    private ConfigurationSection sec(ConfigurationSection parent, String key) {
        return parent == null ? null : parent.getConfigurationSection(key);
    }

    private Material mat(String name, Material def) {
        Material m = name == null ? null : Material.matchMaterial(name);
        return m == null ? def : m;
    }

    public void loadConfigTables() {
        tiers.clear(); ranks.clear(); hoes.clear(); brushes.clear();
        ConfigurationSection s = sec(getConfig(), "poziomy");
        if (s != null) for (String k : s.getKeys(false)) {
            ConfigurationSection t = s.getConfigurationSection(k);
            if (t == null) continue;
            int l = Integer.parseInt(k);
            tiers.put(l, new Tier(l, t.getString("nazwa", "Generator"), mat(t.getString("blok"), Material.COAL_BLOCK),
                    t.getLong("zysk", 1), t.getLong("cena", 100), t.getLong("ulepszenie", 0)));
        }
        s = sec(getConfig(), "rangi");
        if (s != null) for (String k : s.getKeys(false)) {
            ConfigurationSection t = s.getConfigurationSection(k);
            if (t == null) continue;
            int l = Integer.parseInt(k);
            ranks.put(l, new Rank(l, t.getString("nazwa", "Ranga"), t.getString("prefix", "[Ranga]"),
                    t.getLong("koszt", 0), t.getDouble("mnoznik", 1.0), t.getInt("bonus-limit", 0)));
        }
        s = sec(getConfig(), "motyka");
        if (s != null) for (String k : s.getKeys(false)) {
            ConfigurationSection t = s.getConfigurationSection(k);
            if (t == null) continue;
            int l = Integer.parseInt(k);
            hoes.put(l, new HoeLvl(l, t.getString("nazwa", "Motyka"), mat(t.getString("material"), Material.WOODEN_HOE),
                    t.getInt("bonus", 0), t.getLong("koszt", 0)));
        }
        s = sec(sec(getConfig(), "brush"), "poziomy");
        if (s != null) for (String k : s.getKeys(false)) {
            ConfigurationSection t = s.getConfigurationSection(k);
            if (t == null) continue;
            int l = Integer.parseInt(k);
            brushes.put(l, new BrushLvl(l, t.getString("nazwa", "Brush"), t.getInt("promien", 3), t.getLong("koszt", 0)));
        }
        if (tiers.isEmpty()) tiers.put(1, new Tier(1, "Weglowy", Material.COAL_BLOCK, 5, 100, 0));
        if (ranks.isEmpty()) ranks.put(1, new Rank(1, "Gracz", "[Gracz]", 0, 1.0, 0));
        if (hoes.isEmpty()) hoes.put(1, new HoeLvl(1, "Drewniana", Material.WOODEN_HOE, 0, 0));
        if (brushes.isEmpty()) brushes.put(1, new BrushLvl(1, "Podstawowy", 3, 0));
    }

    public void reloadAll() {
        reloadConfig();
        loadConfigTables();
    }

    // ------------------------------------------------------------------ wiadomości

    public Component comp(String mini) {
        return mm.deserialize(mini).decoration(TextDecoration.ITALIC, false);
    }

    public String raw(String key) {
        return getConfig().getString("wiadomosci." + key, key);
    }

    private String fill(String text, String... kv) {
        String r = text;
        for (int i = 0; i + 1 < kv.length; i += 2) r = r.replace(kv[i], kv[i + 1]);
        return r;
    }

    public void send(CommandSender to, String key, String... kv) {
        to.sendMessage(comp(raw("prefix") + fill(raw(key), kv)));
    }

    public void sendLines(CommandSender to, List<String> lines, String... kv) {
        for (String l : lines) to.sendMessage(comp(fill(l, kv)));
    }

    public String fmt(long v) {
        if (v < 1000) return Long.toString(v);
        String[] suf = { "", "k", "M", "B", "T", "Q" };
        double d = v;
        int i = 0;
        while (d >= 1000 && i < suf.length - 1) { d /= 1000; i++; }
        String r = String.format(Locale.US, "%.2f", d);
        if (r.contains(".")) r = r.replaceAll("0+$", "").replaceAll("\\.$", "");
        return r.replace('.', ',') + suf[i];
    }

    private String mult(double m) {
        String r = String.format(Locale.US, "%.2f", m).replaceAll("0+$", "").replaceAll("\\.$", "");
        return r.replace('.', ',');
    }

    // ------------------------------------------------------------------ dane graczy / ekonomia

    public PD pd(UUID u) {
        PD p = players.get(u);
        if (p == null) {
            p = new PD();
            p.bal = getConfig().getLong("startowa-kasa", 200);
            players.put(u, p);
        }
        return p;
    }

    public PD pdOrNull(UUID u) {
        return players.get(u);
    }

    public Map<UUID, PD> allPlayers() {
        return players;
    }

    public long balance(UUID u) {
        return pd(u).bal;
    }

    public void add(UUID u, long amount) {
        pd(u).bal += amount;
    }

    public boolean take(UUID u, long amount) {
        PD p = pd(u);
        if (p.bal < amount) return false;
        p.bal -= amount;
        return true;
    }

    public Rank rank(UUID u) {
        Rank r = ranks.get(pd(u).rank);
        return r != null ? r : ranks.firstEntry().getValue();
    }

    public HoeLvl hoe(UUID u) {
        HoeLvl h = hoes.get(pd(u).hoe);
        return h != null ? h : hoes.firstEntry().getValue();
    }

    public BrushLvl brush(UUID u) {
        BrushLvl b = brushes.get(pd(u).brush);
        return b != null ? b : brushes.firstEntry().getValue();
    }

    public int genLimit(UUID u) {
        return getConfig().getInt("limit-generatorow", 20) + rank(u).bonusLimit();
    }

    // ------------------------------------------------------------------ generatory

    private static String key(String w, int x, int y, int z) {
        return w + ";" + x + ";" + y + ";" + z;
    }

    public Gen gen(Location l) {
        if (l == null || l.getWorld() == null) return null;
        return gens.get(key(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ()));
    }

    public Gen gen(Block b) {
        return gens.get(key(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()));
    }

    public Gen registerGen(Block b, UUID owner, int level) {
        Gen g = new Gen(b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), owner, level, 0);
        gens.put(key(g.world, g.x, g.y, g.z), g);
        return g;
    }

    public void removeGen(Gen g) {
        gens.remove(key(g.world, g.x, g.y, g.z));
    }

    public int genCount(UUID u) {
        int n = 0;
        for (Gen g : gens.values()) if (g.owner.equals(u)) n++;
        return n;
    }

    public long incomePerCycle(Gen g) {
        Tier t = tiers.get(g.level);
        if (t == null) return 0;
        return Math.round(t.income() * rank(g.owner).mult());
    }

    public long totalIncome(UUID u) {
        long s = 0;
        for (Gen g : gens.values()) if (g.owner.equals(u)) s += incomePerCycle(g);
        return s;
    }

    public Block blockOf(Gen g) {
        World w = Bukkit.getWorld(g.world);
        return w == null ? null : w.getBlockAt(g.x, g.y, g.z);
    }

    private void tick() {
        long cycles = Math.max(1, getConfig().getInt("pojemnosc-cykli", 720));
        for (Gen g : gens.values()) {
            long inc = incomePerCycle(g);
            g.stored = Math.min(inc * cycles, g.stored + inc);
        }
    }

    /** Odbiera kasę z generatora (z bonusem w %). Zwraca odebraną kwotę. */
    public long collect(UUID owner, Gen g, int bonusPct) {
        long amt = g.stored * (100 + bonusPct) / 100;
        if (amt <= 0) return 0;
        g.stored = 0;
        add(owner, amt);
        return amt;
    }

    public boolean upgradeGen(Player p, Gen g) {
        Tier cur = tiers.get(g.level);
        Tier next = tiers.get(g.level + 1);
        if (cur == null || next == null || cur.upgrade() <= 0) { send(p, "gen-max"); return false; }
        if (!take(p.getUniqueId(), cur.upgrade())) {
            send(p, "gen-brak-kasy-ulepszenie", "{cena}", fmt(cur.upgrade()), "{kasa}", fmt(balance(p.getUniqueId())));
            return false;
        }
        g.level = next.level();
        Block b = blockOf(g);
        if (b != null) b.setType(next.block());
        send(p, "gen-ulepszono", "{poziom}", String.valueOf(next.level()), "{nazwa}", next.name());
        return true;
    }

    // ------------------------------------------------------------------ przedmioty

    public ItemStack item(Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(comp(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(comp(s));
        meta.lore(l);
        it.setItemMeta(meta);
        return it;
    }

    public ItemStack genItem(int level, int amount) {
        Tier t = tiers.get(level);
        ItemStack it = item(t.block(), "<yellow>Generator <gold>" + t.name() + " <gray>(poz. " + level + ")",
                List.of("<gray>Zysk: <green>" + fmt(t.income()) + "$ <gray>na cykl",
                        "<gray>Postaw i kliknij prawym przyciskiem."));
        it.setAmount(Math.max(1, amount));
        ItemMeta meta = it.getItemMeta();
        meta.getPersistentDataContainer().set(levelKey, PersistentDataType.INTEGER, level);
        it.setItemMeta(meta);
        return it;
    }

    public int itemLevel(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return 0;
        Integer v = it.getItemMeta().getPersistentDataContainer().get(levelKey, PersistentDataType.INTEGER);
        return v == null ? 0 : v;
    }

    public ItemStack toolItem(UUID u, String type) {
        ItemStack it;
        if (type.equals("motyka")) {
            HoeLvl h = hoe(u);
            it = item(h.mat(), "<yellow>Motyka <gold>" + h.name(),
                    List.of("<gray>Poziom: <white>" + h.level(), "<gray>Bonus do kasy: <green>+" + h.bonus() + "%",
                            "<gray>Prawy przycisk na swoim generatorze", "<gray>odbiera z niego kasę."));
        } else {
            BrushLvl b = brush(u);
            it = item(Material.BRUSH, "<yellow>Brush <gold>" + b.name(),
                    List.of("<gray>Poziom: <white>" + b.level(), "<gray>Promień: <white>" + b.radius() + " bloków",
                            "<gray>Prawy przycisk zbiera kasę ze wszystkich", "<gray>Twoich generatorów w promieniu."));
        }
        ItemMeta meta = it.getItemMeta();
        meta.getPersistentDataContainer().set(toolKey, PersistentDataType.STRING, type);
        it.setItemMeta(meta);
        return it;
    }

    public String toolType(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(toolKey, PersistentDataType.STRING);
    }

    public boolean hasTool(Player p, String type) {
        for (ItemStack it : p.getInventory().getContents()) if (type.equals(toolType(it))) return true;
        return false;
    }

    public void giveTool(Player p, String type) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (type.equals(toolType(inv.getItem(i)))) inv.setItem(i, null);
        }
        ItemStack n = toolItem(p.getUniqueId(), type);
        int slot = type.equals("motyka") ? 0 : 1;
        if (inv.getItem(slot) == null) inv.setItem(slot, n);
        else inv.addItem(n).values().forEach(rest -> p.getWorld().dropItemNaturally(p.getLocation(), rest));
    }

    public void ensureTools(Player p) {
        if (!hasTool(p, "motyka")) giveTool(p, "motyka");
        if (!hasTool(p, "brush")) giveTool(p, "brush");
    }

    // ------------------------------------------------------------------ narzędzia / rangi

    /** Motyka: odbiera kasę z jednego generatora z bonusem. */
    public void hoeCollect(Player p, Gen g) {
        if (!g.owner.equals(p.getUniqueId())) { send(p, "gen-cudzy"); return; }
        int bonus = hoe(p.getUniqueId()).bonus();
        long amt = collect(p.getUniqueId(), g, bonus);
        if (amt <= 0) send(p, "gen-brak-zebranych");
        else send(p, "motyka-zebrano", "{kwota}", fmt(amt), "{bonus}", String.valueOf(bonus));
    }

    /** Brush: zbiera kasę ze wszystkich własnych generatorów w promieniu. */
    public void brushCollect(Player p) {
        UUID u = p.getUniqueId();
        long cd = getConfig().getInt("brush.cooldown-ticki", 40) * 50L;
        long now = System.currentTimeMillis();
        Long last = brushUse.get(u);
        if (last != null && now - last < cd) return;
        brushUse.put(u, now);
        int radius = brush(u).radius();
        Location pl = p.getLocation();
        long total = 0;
        int count = 0;
        for (Gen g : gens.values()) {
            if (!g.owner.equals(u) || !g.world.equals(pl.getWorld().getName())) continue;
            double dx = g.x + 0.5 - pl.getX(), dy = g.y + 0.5 - pl.getY(), dz = g.z + 0.5 - pl.getZ();
            if (dx * dx + dy * dy + dz * dz > (double) radius * radius) continue;
            long amt = collect(u, g, 0);
            if (amt > 0) { total += amt; count++; }
        }
        if (count == 0) send(p, "brush-pusto", "{promien}", String.valueOf(radius));
        else send(p, "brush-zebrano", "{kwota}", fmt(total), "{ilosc}", String.valueOf(count));
    }

    public boolean upgradeTool(Player p, String type) {
        UUID u = p.getUniqueId();
        PD d = pd(u);
        boolean hoeType = type.equals("motyka");
        long cost;
        int newLevel;
        String name;
        if (hoeType) {
            HoeLvl next = hoes.get(d.hoe + 1);
            if (next == null) { send(p, "narzedzie-max"); return false; }
            cost = next.cost(); newLevel = next.level(); name = next.name();
        } else {
            BrushLvl next = brushes.get(d.brush + 1);
            if (next == null) { send(p, "narzedzie-max"); return false; }
            cost = next.cost(); newLevel = next.level(); name = next.name();
        }
        if (!take(u, cost)) {
            send(p, "narzedzie-brak-kasy", "{cena}", fmt(cost), "{kasa}", fmt(d.bal));
            return false;
        }
        if (hoeType) d.hoe = newLevel; else d.brush = newLevel;
        giveTool(p, type);
        send(p, "narzedzie-ulepszone", "{narzedzie}", hoeType ? "Motykę" : "Brush", "{poziom}", String.valueOf(newLevel), "{nazwa}", name);
        return true;
    }

    public boolean buyRank(Player p, int level) {
        UUID u = p.getUniqueId();
        PD d = pd(u);
        Rank r = ranks.get(level);
        if (r == null) return false;
        if (level <= d.rank) { send(p, "ranga-posiadana"); return false; }
        if (level > d.rank + 1) {
            Rank need = ranks.get(d.rank + 1);
            send(p, "ranga-kolejnosc", "{ranga}", need == null ? "?" : need.name());
            return false;
        }
        if (!take(u, r.cost())) {
            send(p, "ranga-brak-kasy", "{cena}", fmt(r.cost()), "{kasa}", fmt(d.bal));
            return false;
        }
        d.rank = level;
        refreshName(p);
        send(p, "ranga-kupiona", "{ranga}", r.name(), "{mnoznik}", mult(r.mult()), "{limit}", String.valueOf(genLimit(u)));
        return true;
    }

    public void refreshName(Player p) {
        p.playerListName(comp(rank(p.getUniqueId()).prefix() + " <white>" + p.getName()));
    }

    // ------------------------------------------------------------------ świat / spawn

    public boolean protectedWorld(World w) {
        return getConfig().getBoolean("ochrona-mapy", true) && genWorld != null && genWorld.equals(w.getName());
    }

    public boolean isGenWorld(World w) {
        return genWorld == null || genWorld.equals(w.getName());
    }

    public boolean inGenWorld(World w) {
        return genWorld != null && genWorld.equals(w.getName());
    }

    public Location spawn() {
        if (spawnStr == null) return null;
        try {
            String[] s = spawnStr.split(";");
            World w = Bukkit.getWorld(s[0]);
            if (w == null) return null;
            return new Location(w, Double.parseDouble(s[1]), Double.parseDouble(s[2]), Double.parseDouble(s[3]),
                    Float.parseFloat(s[4]), Float.parseFloat(s[5]));
        } catch (Exception e) {
            return null;
        }
    }

    private void setup(Player p) {
        Location l = p.getLocation();
        genWorld = l.getWorld().getName();
        spawnStr = genWorld + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ() + ";" + l.getYaw() + ";" + l.getPitch();
        l.getWorld().setSpawnLocation(l);
        saveData();
        send(p, "setup-ok", "{swiat}", genWorld);
    }

    // ------------------------------------------------------------------ scoreboard

    public void updateBoards() {
        if (!getConfig().getBoolean("scoreboard", true)) return;
        for (Player p : Bukkit.getOnlinePlayers()) updateBoard(p);
    }

    public void updateBoard(Player p) {
        UUID u = p.getUniqueId();
        Scoreboard b = boards.computeIfAbsent(u, k -> Bukkit.getScoreboardManager().getNewScoreboard());
        Objective old = b.getObjective("gencash");
        if (old != null) old.unregister();
        Objective o = b.registerNewObjective("gencash", Criteria.DUMMY, comp("<gold><bold>GENCASH"));
        o.setDisplaySlot(DisplaySlot.SIDEBAR);
        int perMin = (int) (60 / Math.max(1, getConfig().getInt("interwal-sekundy", 5)));
        String[] lines = {
                "§r",
                "§7Kasa: §6" + fmt(balance(u)) + "$",
                "§7Ranga: §f" + rank(u).name(),
                "§7Generatory: §f" + genCount(u) + "/" + genLimit(u),
                "§7Zysk/min: §a" + fmt(totalIncome(u) * perMin) + "$",
                "§r§r",
                "§7Motyka: §e" + hoe(u).name(),
                "§7Brush: §e" + brush(u).name(),
        };
        int score = lines.length;
        for (String l : lines) o.getScore(l).setScore(score--);
        if (p.getScoreboard() != b) p.setScoreboard(b);
    }

    public void dropBoard(UUID u) {
        boards.remove(u);
    }

    // ------------------------------------------------------------------ zapis danych

    private void loadData() {
        data = YamlConfiguration.loadConfiguration(dataFile);
        genWorld = data.getString("swiat-gencash");
        spawnStr = data.getString("spawn");
        ConfigurationSection ps = data.getConfigurationSection("gracze");
        if (ps != null) for (String k : ps.getKeys(false)) {
            try {
                UUID u = UUID.fromString(k);
                ConfigurationSection s = ps.getConfigurationSection(k);
                if (s == null) continue;
                PD d = new PD();
                d.bal = s.getLong("kasa", 0);
                d.rank = s.getInt("ranga", 1);
                d.hoe = s.getInt("motyka", 1);
                d.brush = s.getInt("brush", 1);
                d.name = s.getString("nick", "");
                players.put(u, d);
            } catch (IllegalArgumentException ignored) {
            }
        }
        ConfigurationSection gs = data.getConfigurationSection("generatory");
        if (gs != null) for (String k : gs.getKeys(false)) {
            ConfigurationSection s = gs.getConfigurationSection(k);
            if (s == null) continue;
            try {
                Gen g = new Gen(s.getString("swiat"), s.getInt("x"), s.getInt("y"), s.getInt("z"),
                        UUID.fromString(s.getString("wlasciciel", "")), s.getInt("poziom", 1), s.getLong("zebrane", 0));
                gens.put(key(g.world, g.x, g.y, g.z), g);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void saveData() {
        YamlConfiguration out = new YamlConfiguration();
        if (genWorld != null) out.set("swiat-gencash", genWorld);
        if (spawnStr != null) out.set("spawn", spawnStr);
        for (Map.Entry<UUID, PD> e : players.entrySet()) {
            String b = "gracze." + e.getKey();
            PD d = e.getValue();
            out.set(b + ".kasa", d.bal);
            out.set(b + ".ranga", d.rank);
            out.set(b + ".motyka", d.hoe);
            out.set(b + ".brush", d.brush);
            out.set(b + ".nick", d.name);
        }
        int i = 0;
        for (Gen g : gens.values()) {
            String b = "generatory." + (i++);
            out.set(b + ".swiat", g.world);
            out.set(b + ".x", g.x);
            out.set(b + ".y", g.y);
            out.set(b + ".z", g.z);
            out.set(b + ".wlasciciel", g.owner.toString());
            out.set(b + ".poziom", g.level);
            out.set(b + ".zebrane", g.stored);
        }
        try {
            getDataFolder().mkdirs();
            out.save(dataFile);
        } catch (IOException e) {
            getLogger().warning("Nie udalo sie zapisac danych: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ komendy

    private Player player(CommandSender s) {
        if (s instanceof Player p) return p;
        send(s, "tylko-gracz");
        return null;
    }

    private boolean admin(CommandSender s) {
        if (s.hasPermission("gencash.admin")) return true;
        send(s, "brak-uprawnien");
        return false;
    }

    private Long parseAmount(CommandSender s, String text) {
        try {
            long v = Long.parseLong(text);
            if (v > 0) return v;
        } catch (NumberFormatException ignored) {
        }
        send(s, "zla-liczba");
        return null;
    }

    private UUID findPlayer(CommandSender s, String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.getUniqueId();
        for (Map.Entry<UUID, PD> e : players.entrySet())
            if (e.getValue().name.equalsIgnoreCase(name)) return e.getKey();
        send(s, "nie-znaleziono-gracza", "{gracz}", name);
        return null;
    }

    private String nameOf(UUID u) {
        Player p = Bukkit.getPlayer(u);
        if (p != null) return p.getName();
        PD d = players.get(u);
        return d == null || d.name.isEmpty() ? "?" : d.name;
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        switch (c.getName().toLowerCase(Locale.ROOT)) {
            case "kasa" -> cmdKasa(s, a);
            case "portfel" -> { Player p = player(s); if (p != null) cmdPortfel(p); }
            case "sklep" -> { Player p = player(s); if (p != null) Gui.openShop(this, p); }
            case "ranga" -> { Player p = player(s); if (p != null) Gui.openRanks(this, p); }
            case "motyka" -> { Player p = player(s); if (p != null) Gui.openUpgrade(this, p, "motyka"); }
            case "brush" -> { Player p = player(s); if (p != null) Gui.openUpgrade(this, p, "brush"); }
            case "pay" -> cmdPay(s, a);
            case "spawn" -> cmdSpawn(s);
            case "top" -> cmdTop(s);
            case "gencash" -> cmdGencash(s, a);
            default -> { }
        }
        return true;
    }

    private void cmdKasa(CommandSender s, String[] a) {
        if (a.length >= 1) {
            UUID u = findPlayer(s, a[0]);
            if (u == null) return;
            send(s, "kasa-gracza", "{gracz}", nameOf(u), "{kwota}", fmt(balance(u)));
            return;
        }
        Player p = player(s);
        if (p != null) send(p, "kasa", "{kwota}", fmt(balance(p.getUniqueId())));
    }

    private void cmdPortfel(Player p) {
        UUID u = p.getUniqueId();
        int cyc = Math.max(1, getConfig().getInt("interwal-sekundy", 5));
        long inc = totalIncome(u);
        sendLines(p, getConfig().getStringList("portfel"),
                "{kasa}", fmt(balance(u)),
                "{ranga}", rank(u).name(),
                "{mnoznik}", mult(rank(u).mult()),
                "{generatory}", String.valueOf(genCount(u)),
                "{limit}", String.valueOf(genLimit(u)),
                "{zysk}", fmt(inc),
                "{zysk-min}", fmt(inc * (60 / cyc)),
                "{motyka}", hoe(u).name() + " (poz. " + hoe(u).level() + ", +" + hoe(u).bonus() + "%)",
                "{brush}", brush(u).name() + " (poz. " + brush(u).level() + ", promień " + brush(u).radius() + ")");
    }

    private void cmdPay(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null) return;
        if (a.length < 2) { send(p, "pay-uzycie"); return; }
        UUID target = findPlayer(p, a[0]);
        if (target == null) return;
        if (target.equals(p.getUniqueId())) { send(p, "pay-siebie"); return; }
        Long amt = parseAmount(p, a[1]);
        if (amt == null) return;
        long min = getConfig().getLong("min-przelew", 1);
        if (amt < min) { send(p, "pay-min", "{min}", fmt(min)); return; }
        if (!take(p.getUniqueId(), amt)) { send(p, "pay-brak-kasy", "{kasa}", fmt(balance(p.getUniqueId()))); return; }
        add(target, amt);
        send(p, "pay-wyslano", "{kwota}", fmt(amt), "{gracz}", nameOf(target));
        Player tp = Bukkit.getPlayer(target);
        if (tp != null) send(tp, "pay-otrzymano", "{kwota}", fmt(amt), "{gracz}", p.getName());
    }

    private void cmdSpawn(CommandSender s) {
        Player p = player(s);
        if (p == null) return;
        Location l = spawn();
        if (l == null) { send(p, "spawn-brak"); return; }
        p.teleport(l);
        send(p, "spawn-tp");
    }

    private void cmdTop(CommandSender s) {
        List<Map.Entry<UUID, PD>> list = new ArrayList<>(players.entrySet());
        list.sort((x, y) -> Long.compare(y.getValue().bal, x.getValue().bal));
        s.sendMessage(comp(raw("top-naglowek")));
        for (int i = 0; i < Math.min(10, list.size()); i++) {
            Map.Entry<UUID, PD> e = list.get(i);
            s.sendMessage(comp(fill(raw("top-wiersz"), "{miejsce}", String.valueOf(i + 1),
                    "{gracz}", nameOf(e.getKey()), "{kwota}", fmt(e.getValue().bal))));
        }
    }

    private void cmdGencash(CommandSender s, String[] a) {
        if (a.length == 0) {
            Player p = player(s);
            if (p != null) Gui.openMenu(this, p);
            return;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "pomoc", "help" -> sendLines(s, getConfig().getStringList("wiadomosci.pomoc"));
            case "top" -> cmdTop(s);
            case "sklep" -> { Player p = player(s); if (p != null) Gui.openShop(this, p); }
            case "setup" -> {
                Player p = player(s);
                if (p != null && admin(s)) setup(p);
            }
            case "reload" -> {
                if (!admin(s)) return;
                reloadAll();
                send(s, "reload");
            }
            case "daj" -> {
                if (!admin(s)) return;
                if (a.length < 3) { s.sendMessage(comp("<red>Użycie: /gencash daj <gracz> <poziom> [ilość]")); return; }
                Player target = Bukkit.getPlayerExact(a[1]);
                if (target == null) { send(s, "nie-znaleziono-gracza", "{gracz}", a[1]); return; }
                Long lvl = parseAmount(s, a[2]);
                if (lvl == null) return;
                if (!tiers.containsKey(lvl.intValue())) { send(s, "zly-poziom", "{max}", String.valueOf(tiers.lastKey())); return; }
                int n = 1;
                if (a.length > 3) { Long q = parseAmount(s, a[3]); if (q == null) return; n = (int) Math.min(64, q); }
                target.getInventory().addItem(genItem(lvl.intValue(), n)).values()
                        .forEach(rest -> target.getWorld().dropItemNaturally(target.getLocation(), rest));
                String tn = tiers.get(lvl.intValue()).name();
                send(s, "dano-generator", "{ilosc}", String.valueOf(n), "{nazwa}", tn, "{gracz}", target.getName());
                send(target, "otrzymano-generator", "{ilosc}", String.valueOf(n), "{nazwa}", tn);
            }
            case "dajkase" -> {
                if (!admin(s)) return;
                if (a.length < 3) { s.sendMessage(comp("<red>Użycie: /gencash dajkase <gracz> <kwota>")); return; }
                UUID u = findPlayer(s, a[1]);
                if (u == null) return;
                Long amt = parseAmount(s, a[2]);
                if (amt == null) return;
                add(u, amt);
                send(s, "dano-kase", "{kwota}", fmt(amt), "{gracz}", nameOf(u));
            }
            case "ustawranga" -> {
                if (!admin(s)) return;
                if (a.length < 3) { s.sendMessage(comp("<red>Użycie: /gencash ustawranga <gracz> <numer rangi>")); return; }
                UUID u = findPlayer(s, a[1]);
                if (u == null) return;
                Long lvl = parseAmount(s, a[2]);
                if (lvl == null) return;
                Rank r = ranks.get(lvl.intValue());
                if (r == null) { send(s, "zly-poziom", "{max}", String.valueOf(ranks.lastKey())); return; }
                pd(u).rank = r.level();
                Player tp = Bukkit.getPlayer(u);
                if (tp != null) refreshName(tp);
                send(s, "ranga-ustawiona", "{ranga}", r.name(), "{gracz}", nameOf(u));
            }
            default -> send(s, "nieznana-komenda");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] a) {
        List<String> out = new ArrayList<>();
        String name = c.getName().toLowerCase(Locale.ROOT);
        if (name.equals("gencash")) {
            if (a.length == 1) {
                for (String x : new String[] { "pomoc", "top", "sklep", "setup", "daj", "dajkase", "ustawranga", "reload" })
                    if (x.startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(x);
            } else if (a.length == 2 && List.of("daj", "dajkase", "ustawranga").contains(a[0].toLowerCase(Locale.ROOT))) {
                for (Player p : Bukkit.getOnlinePlayers())
                    if (p.getName().toLowerCase(Locale.ROOT).startsWith(a[1].toLowerCase(Locale.ROOT))) out.add(p.getName());
            } else if (a.length == 3 && a[0].equalsIgnoreCase("daj")) {
                for (Integer l : tiers.keySet()) out.add(String.valueOf(l));
            } else if (a.length == 3 && a[0].equalsIgnoreCase("ustawranga")) {
                for (Integer l : ranks.keySet()) out.add(String.valueOf(l));
            }
        } else if ((name.equals("pay") || name.equals("kasa")) && a.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers())
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(p.getName());
        }
        return out;
    }
}
