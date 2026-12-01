package pl.gencash;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import pl.gencash.GenCashPlugin.BrushLvl;
import pl.gencash.GenCashPlugin.Gen;
import pl.gencash.GenCashPlugin.HoeLvl;
import pl.gencash.GenCashPlugin.PD;
import pl.gencash.GenCashPlugin.Rank;
import pl.gencash.GenCashPlugin.Tier;

/** Wszystkie okna GUI (po polsku). Kliknięcia obsługuje {@link #click}. */
public final class Gui {

    private Gui() {}

    public static final class Holder implements InventoryHolder {
        public final String type;
        public String arg = "";
        public Gen gen;
        public final Map<Integer, String> actions = new HashMap<>();
        Inventory inv;

        Holder(String type) { this.type = type; }

        @Override
        public Inventory getInventory() { return inv; }
    }

    private static Inventory create(GenCashPlugin pl, Holder h, int size, String title) {
        Inventory inv = Bukkit.createInventory(h, size, pl.comp(title));
        h.inv = inv;
        ItemStack pane = pl.item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < size; i++) inv.setItem(i, pane);
        return inv;
    }

    // ------------------------------------------------------------------ generator

    public static void openGen(GenCashPlugin pl, Player p, Gen g) {
        Tier t = pl.tiers.get(g.level);
        if (t == null) return;
        Holder h = new Holder("gen");
        h.gen = g;
        Inventory inv = create(pl, h, 27, "<dark_gray>Generator <gold>" + t.name() + " <gray>(poz. " + g.level + ")");

        long inc = pl.incomePerCycle(g);
        inv.setItem(11, pl.item(Material.GOLD_INGOT, "<gold>Odbierz kasę",
                List.of("<gray>Zebrano: <gold>" + pl.fmt(g.stored) + "$", "", "<yellow>Kliknij, aby odebrać")));
        h.actions.put(11, "collect");

        inv.setItem(13, pl.item(t.block(), "<yellow>Generator " + t.name(),
                List.of("<gray>Poziom: <white>" + g.level + "<gray>/<white>" + pl.tiers.lastKey(),
                        "<gray>Zysk: <green>" + pl.fmt(inc) + "$ <gray>na cykl",
                        "<gray>Mnożnik rangi: <yellow>x" + String.format(java.util.Locale.US, "%.2f", pl.rank(g.owner).mult()))));

        Tier next = pl.tiers.get(g.level + 1);
        if (next != null && t.upgrade() > 0) {
            inv.setItem(15, pl.item(Material.EMERALD, "<green>Ulepsz do poziomu " + next.level(),
                    List.of("<gray>Nowy typ: <white>" + next.name(),
                            "<gray>Nowy zysk: <green>" + pl.fmt(next.income()) + "$ <gray>(bazowo)",
                            "<gray>Koszt: <gold>" + pl.fmt(t.upgrade()) + "$", "", "<yellow>Kliknij, aby ulepszyć")));
            h.actions.put(15, "upgrade");
        } else {
            inv.setItem(15, pl.item(Material.BARRIER, "<red>Maksymalny poziom", List.of()));
        }

        inv.setItem(22, pl.item(Material.CHEST, "<red>Zabierz generator",
                List.of("<gray>Zbierze kasę i zwróci generator", "<gray>do Twojego ekwipunku.")));
        h.actions.put(22, "pickup");
        p.openInventory(inv);
    }

    /** Zabiera generator: wypłaca zebraną kasę i oddaje przedmiot. */
    public static void pickup(GenCashPlugin pl, Player p, Gen g) {
        Block b = pl.blockOf(g);
        pl.collect(g.owner, g, 0);
        pl.removeGen(g);
        if (b != null) b.setType(Material.AIR);
        p.getInventory().addItem(pl.genItem(g.level, 1)).values()
                .forEach(rest -> p.getWorld().dropItemNaturally(p.getLocation(), rest));
        pl.send(p, "gen-zabrano");
    }

    // ------------------------------------------------------------------ sklep

    public static void openShop(GenCashPlugin pl, Player p) {
        Holder h = new Holder("shop");
        Inventory inv = create(pl, h, 27, "<dark_gray>" + pl.raw("sklep-tytul"));
        long bal = pl.balance(p.getUniqueId());
        int slot = 9;
        for (Tier t : pl.tiers.values()) {
            if (slot > 17) break;
            inv.setItem(slot, pl.item(t.block(), "<yellow>Generator <gold>" + t.name() + " <gray>(poz. " + t.level() + ")",
                    List.of("<gray>Zysk: <green>" + pl.fmt(t.income()) + "$ <gray>na cykl",
                            "<gray>Cena: <gold>" + pl.fmt(t.price()) + "$",
                            "<gray>Twoja kasa: <gold>" + pl.fmt(bal) + "$", "", "<yellow>Kliknij, aby kupić")));
            h.actions.put(slot, "buy:" + t.level());
            slot++;
        }
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------ rangi

    public static void openRanks(GenCashPlugin pl, Player p) {
        Holder h = new Holder("ranks");
        Inventory inv = create(pl, h, 27, "<dark_gray>" + pl.raw("rangi-tytul"));
        PD d = pl.pd(p.getUniqueId());
        int slot = 9;
        for (Rank r : pl.ranks.values()) {
            if (slot > 17) break;
            String status;
            Material m;
            if (r.level() <= d.rank) { status = "<green>Posiadasz"; m = Material.LIME_CONCRETE; }
            else if (r.level() == d.rank + 1) { status = "<yellow>Kliknij, aby kupić"; m = Material.GOLD_BLOCK; h.actions.put(slot, "rank:" + r.level()); }
            else { status = "<red>Najpierw kup niższe rangi"; m = Material.RED_CONCRETE; }
            inv.setItem(slot, pl.item(m, r.prefix() + " <white>" + r.name(),
                    List.of("<gray>Mnożnik zysku: <yellow>x" + String.format(java.util.Locale.US, "%.2f", r.mult()),
                            "<gray>Bonus limitu generatorów: <white>+" + r.bonusLimit(),
                            "<gray>Koszt: <gold>" + pl.fmt(r.cost()) + "$", "", status)));
            slot++;
        }
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------ motyka / brush

    public static void openUpgrade(GenCashPlugin pl, Player p, String type) {
        UUID u = p.getUniqueId();
        PD d = pl.pd(u);
        boolean hoe = type.equals("motyka");
        Holder h = new Holder("upgrade");
        h.arg = type;
        Inventory inv = create(pl, h, 27, "<dark_gray>" + pl.raw(hoe ? "motyka-tytul" : "brush-tytul"));
        inv.setItem(11, pl.toolItem(u, type));

        ItemStack nextItem;
        if (hoe) {
            HoeLvl n = pl.hoes.get(d.hoe + 1);
            nextItem = n == null ? null : pl.item(n.mat(), "<green>Ulepsz do: <gold>" + n.name(),
                    List.of("<gray>Poziom: <white>" + n.level(), "<gray>Bonus do kasy: <green>+" + n.bonus() + "%",
                            "<gray>Koszt: <gold>" + pl.fmt(n.cost()) + "$", "", "<yellow>Kliknij, aby ulepszyć"));
        } else {
            BrushLvl n = pl.brushes.get(d.brush + 1);
            nextItem = n == null ? null : pl.item(Material.BRUSH, "<green>Ulepsz do: <gold>" + n.name(),
                    List.of("<gray>Poziom: <white>" + n.level(), "<gray>Promień: <white>" + n.radius() + " bloków",
                            "<gray>Koszt: <gold>" + pl.fmt(n.cost()) + "$", "", "<yellow>Kliknij, aby ulepszyć"));
        }
        if (nextItem == null) {
            inv.setItem(15, pl.item(Material.BARRIER, "<red>Maksymalny poziom", List.of()));
        } else {
            inv.setItem(15, nextItem);
            h.actions.put(15, "upgradetool");
        }
        inv.setItem(22, pl.item(Material.HOPPER, "<aqua>Odbierz brakujące narzędzie",
                List.of("<gray>Gdy zgubisz narzędzie, kliknij tutaj.")));
        h.actions.put(22, "tool");
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------ menu

    public static void openMenu(GenCashPlugin pl, Player p) {
        Holder h = new Holder("menu");
        Inventory inv = create(pl, h, 27, "<dark_gray>" + pl.raw("menu-tytul"));
        Object[][] entries = {
                { 10, Material.CHEST, "<yellow>Sklep generatorów", "sklep" },
                { 11, Material.NETHER_STAR, "<light_purple>Rangi", "ranga" },
                { 12, Material.DIAMOND_HOE, "<aqua>Ulepszanie motyki", "motyka" },
                { 13, Material.BRUSH, "<aqua>Ulepszanie brusha", "brush" },
                { 14, Material.GOLD_INGOT, "<gold>Portfel", "portfel" },
                { 15, Material.TOTEM_OF_UNDYING, "<green>Ranking najbogatszych", "top" },
                { 16, Material.COMPASS, "<white>Spawn", "spawn" },
        };
        for (Object[] e : entries) {
            int slot = (Integer) e[0];
            inv.setItem(slot, pl.item((Material) e[1], (String) e[2], List.of("<yellow>Kliknij, aby otworzyć")));
            h.actions.put(slot, "cmd:" + e[3]);
        }
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------ obsługa kliknięć

    public static void click(GenCashPlugin pl, Player p, Holder h, String act) {
        if (act.startsWith("cmd:")) {
            String cmd = act.substring(4);
            p.closeInventory();
            Bukkit.getScheduler().runTask(pl, () -> p.performCommand(cmd));
            return;
        }
        switch (h.type) {
            case "gen" -> {
                Gen g = h.gen;
                Block b = g == null ? null : pl.blockOf(g);
                if (g == null || b == null || pl.gen(b) != g) { p.closeInventory(); return; }
                if (!g.owner.equals(p.getUniqueId())) { pl.send(p, "gen-cudzy"); p.closeInventory(); return; }
                switch (act) {
                    case "collect" -> {
                        long amt = pl.collect(p.getUniqueId(), g, 0);
                        if (amt <= 0) pl.send(p, "gen-brak-zebranych");
                        else pl.send(p, "gen-odebrano", "{kwota}", pl.fmt(amt));
                        openGen(pl, p, g);
                    }
                    case "upgrade" -> {
                        pl.upgradeGen(p, g);
                        openGen(pl, p, g);
                    }
                    case "pickup" -> {
                        p.closeInventory();
                        pickup(pl, p, g);
                    }
                    default -> { }
                }
            }
            case "shop" -> {
                if (!act.startsWith("buy:")) return;
                Tier t = pl.tiers.get(Integer.parseInt(act.substring(4)));
                if (t == null) return;
                if (p.getInventory().firstEmpty() == -1) { pl.send(p, "sklep-brak-miejsca"); return; }
                if (!pl.take(p.getUniqueId(), t.price())) {
                    pl.send(p, "sklep-brak-kasy", "{cena}", pl.fmt(t.price()), "{kasa}", pl.fmt(pl.balance(p.getUniqueId())));
                    return;
                }
                p.getInventory().addItem(pl.genItem(t.level(), 1));
                pl.send(p, "sklep-kupiono", "{nazwa}", t.name(), "{cena}", pl.fmt(t.price()));
                openShop(pl, p);
            }
            case "ranks" -> {
                if (!act.startsWith("rank:")) return;
                pl.buyRank(p, Integer.parseInt(act.substring(5)));
                openRanks(pl, p);
            }
            case "upgrade" -> {
                if (act.equals("upgradetool")) {
                    pl.upgradeTool(p, h.arg);
                    openUpgrade(pl, p, h.arg);
                } else if (act.equals("tool")) {
                    pl.giveTool(p, h.arg);
                    pl.send(p, "narzedzie-odebrano");
                }
            }
            default -> { }
        }
    }
}
