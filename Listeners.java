package pl.gencash;

import java.util.UUID;

import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import pl.gencash.GenCashPlugin.Gen;
import pl.gencash.GenCashPlugin.Tier;

public final class Listeners implements Listener {

    private final GenCashPlugin pl;

    public Listeners(GenCashPlugin pl) {
        this.pl = pl;
    }

    private boolean admin(Player p) {
        return p.hasPermission("gencash.admin");
    }

    // ------------------------------------------------------------------ gracz

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        pl.pd(p.getUniqueId()).name = p.getName();
        pl.ensureTools(p);
        pl.refreshName(p);
        pl.updateBoard(p);
        if (pl.getConfig().getBoolean("teleport-na-spawn", true)) {
            Location s = pl.spawn();
            if (s != null) Bukkit.getScheduler().runTask(pl, () -> p.teleport(s));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        pl.dropBoard(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (pl.getConfig().getBoolean("teleport-na-spawn", true)) {
            Location s = pl.spawn();
            if (s != null) e.setRespawnLocation(s);
        }
        Bukkit.getScheduler().runTask(pl, () -> pl.ensureTools(p));
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(it -> pl.toolType(it) != null);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (pl.toolType(e.getItemDrop().getItemStack()) != null) {
            e.setCancelled(true);
            pl.send(e.getPlayer(), "tego-nie-mozna");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        String prefix = pl.rank(u).prefix();
        e.renderer(ChatRenderer.viewerUnaware((source, name, message) ->
                pl.comp(prefix + " ").append(name).append(Component.text(": ", NamedTextColor.GRAY)).append(message)));
    }

    // ------------------------------------------------------------------ generatory

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        int lvl = pl.itemLevel(e.getItemInHand());
        if (lvl > 0) {
            if (!pl.isGenWorld(e.getBlock().getWorld())) {
                e.setCancelled(true);
                pl.send(p, "gen-zly-swiat");
                return;
            }
            UUID u = p.getUniqueId();
            Tier t = pl.tiers.get(lvl);
            if (t == null) { e.setCancelled(true); return; }
            if (pl.genCount(u) >= pl.genLimit(u) && !admin(p)) {
                e.setCancelled(true);
                pl.send(p, "gen-limit", "{limit}", String.valueOf(pl.genLimit(u)));
                return;
            }
            e.getBlock().setType(t.block());
            pl.registerGen(e.getBlock(), u, lvl);
            pl.send(p, "gen-postawiono", "{nazwa}", t.name());
            return;
        }
        if (pl.protectedWorld(e.getBlock().getWorld()) && !admin(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Block b = e.getBlock();
        Gen g = pl.gen(b);
        if (g != null) {
            e.setCancelled(true);
            if (g.owner.equals(p.getUniqueId()) || admin(p)) Gui.pickup(pl, p, g);
            else pl.send(p, "gen-cudzy");
            return;
        }
        if (pl.protectedWorld(b.getWorld()) && !admin(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (pl.protectedWorld(e.getLocation().getWorld())) e.blockList().clear();
        else e.blockList().removeIf(b -> pl.gen(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (pl.protectedWorld(e.getBlock().getWorld())) e.blockList().clear();
        else e.blockList().removeIf(b -> pl.gen(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        for (Block b : e.getBlocks()) if (pl.gen(b) != null) { e.setCancelled(true); return; }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        for (Block b : e.getBlocks()) if (pl.gen(b) != null) { e.setCancelled(true); return; }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action a = e.getAction();
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();

        String tool = pl.toolType(hand);
        if (tool != null) {
            if (a == Action.RIGHT_CLICK_BLOCK || a == Action.RIGHT_CLICK_AIR) {
                e.setCancelled(true);
                if (tool.equals("brush")) {
                    pl.brushCollect(p);
                } else if (a == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null) {
                    Gen g = pl.gen(e.getClickedBlock());
                    if (g != null) pl.hoeCollect(p, g);
                }
            }
            return;
        }

        if (a != Action.RIGHT_CLICK_BLOCK) return;
        Block b = e.getClickedBlock();
        if (b == null) return;
        Gen g = pl.gen(b);
        if (g == null) return;
        if (pl.itemLevel(hand) > 0 && p.isSneaking()) return; // pozwól postawić kolejny generator
        e.setCancelled(true);
        if (!g.owner.equals(p.getUniqueId())) {
            pl.send(p, "gen-cudzy");
            return;
        }
        Gui.openGen(pl, p, g);
    }

    // ------------------------------------------------------------------ GUI

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof Gui.Holder h)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != top) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        String act = h.actions.get(e.getRawSlot());
        if (act != null) Gui.click(pl, p, h, act);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Gui.Holder) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ świat

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (pl.getConfig().getBoolean("bez-glodu", true) && pl.inGenWorld(e.getEntity().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onWeather(WeatherChangeEvent e) {
        if (e.toWeatherState() && pl.getConfig().getBoolean("bez-pogody", true) && pl.inGenWorld(e.getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (!pl.getConfig().getBoolean("bez-mobow", true) || !pl.inGenWorld(e.getLocation().getWorld())) return;
        CreatureSpawnEvent.SpawnReason r = e.getSpawnReason();
        if (r == CreatureSpawnEvent.SpawnReason.SPAWNER_EGG || r == CreatureSpawnEvent.SpawnReason.CUSTOM
                || r == CreatureSpawnEvent.SpawnReason.COMMAND) return;
        e.setCancelled(true);
    }
}
