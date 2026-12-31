package ru.skyslam;

import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class SkySlamPlugin extends JavaPlugin implements Listener {

    private static final String ITEM_NAME = "Воздушный кулак";
    private static final double RADIUS = 15.0;          // радиус поиска цели
    private static final double LAUNCH_VELOCITY = 1.5;  // сила подброса (~20 блоков вверх)
    private static final double FALL_DAMAGE = 6.0;      // 3 сердца при падении
    private static final double EXPLOSION_DAMAGE = 4.0; // 2 сердца взрыв
    private static final int COOLDOWN_MS = 10000;

    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, UUID> airborne = new HashMap<>(); // жертва -> кастер
    private NamespacedKey key;

    @Override
    public void onEnable() {
        key = new NamespacedKey(this, "sky_slam");
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("skyslam")).setExecutor((sender, cmd, label, args) -> {
            if (sender instanceof Player p && p.hasPermission("skyslam.give")) {
                p.getInventory().addItem(createItem());
                p.sendMessage(ChatColor.AQUA + "Вы получили " + ITEM_NAME + "!");
                return true;
            }
            return false;
        });
        getLogger().info("SkySlam включён!");
    }

    private ItemStack createItem() {
        ItemStack item = new ItemStack(Material.FEATHER);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.AQUA + ITEM_NAME);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isOurItem(ItemStack item) {
        if (item == null || item.getType() != Material.FEATHER) return false;
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;

        ItemStack item = e.getItem();
        if (!isOurItem(item)) return;

        e.setCancelled(true);
        Player p = e.getPlayer();

        long now = System.currentTimeMillis();
        if (now - cooldowns.getOrDefault(p.getUniqueId(), 0L) < COOLDOWN_MS) return;

        Player target = null;
        double best = RADIUS;
        for (Player o : p.getWorld().getPlayers()) {
            if (o.equals(p) || o.isDead() || o.getGameMode() == GameMode.SPECTATOR) continue;
            double d = o.getLocation().distance(p.getLocation());
            if (d < best) { best = d; target = o; }
        }
        if (target == null) {
            p.sendMessage(ChatColor.GRAY + "Рядом нет противника — кулак не сработал.");
            return;
        }

        cooldowns.put(p.getUniqueId(), now);
        item.setAmount(item.getAmount() - 1);
        p.getInventory().setItemInMainHand(item.getAmount() > 0 ? item : null);

        launch(p, target);
    }

    private void launch(Player caster, Player target) {
        airborne.put(target.getUniqueId(), caster.getUniqueId());

        target.sendMessage(ChatColor.AQUA + "Воздушный кулак подбрасывает тебя в небо!");
        target.getWorld().playSound(target.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 2f, 0.7f);
        target.getWorld().spawnParticle(Particle.CLOUD,
                target.getLocation(), 25, 0.6, 0.2, 0.6, 0.05);

        target.setVelocity(new Vector(0, LAUNCH_VELOCITY, 0));

        // страховка: если жертва застряла или упала в воду, через 30 секунд забыть про неё
        new BukkitRunnable() {
            @Override public void run() {
                airborne.remove(target.getUniqueId());
            }
        }.runTaskLater(this, 20L * 30);
    }

    @EventHandler
    public void onFall(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player target)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        UUID casterId = airborne.remove(target.getUniqueId());
        if (casterId == null) return;

        e.setCancelled(true); // свой урон от падения не нужен — считаем сами

        Player caster = getServer().getPlayer(casterId);

        target.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER,
                target.getLocation(), 1, 0, 0, 0, 0);
        target.getWorld().playSound(target.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 1f);
        target.getWorld().spawnParticle(Particle.CLOUD,
                target.getLocation(), 30, 1.0, 0.3, 1.0, 0.1);

        if (caster != null && caster.isOnline()) {
            target.damage(FALL_DAMAGE, caster);
            target.damage(EXPLOSION_DAMAGE, caster);
        } else {
            target.damage(FALL_DAMAGE);
            target.damage(EXPLOSION_DAMAGE);
        }

        target.sendMessage(ChatColor.AQUA + "Земля встречает тебя взрывом! (-5 сердец)");
    }
}
