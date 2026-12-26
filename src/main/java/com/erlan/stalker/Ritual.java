package com.erlan.stalker;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.List;

/**
 * The final fight, kept on the server. Stand in the circle to charge the seal, hit the stalker
 * while it is stunned, three times. Only the banished flag and the circle position are saved.
 */
public class Ritual extends SavedData {
    private static final int FULL_CHARGE = 600, STUN_TICKS = 300;

    private boolean banished;
    private BlockPos center;
    private boolean running; // false after a restart: the seal is handed back
    private int phase, charge, stun, empty;
    private int strikeTicks, spawnFailureTicks;
    private BlockPos strikeTarget;
    private float health;
    private StalkerEntity boss;
    private final ServerBossEvent bar = new ServerBossEvent(Component.empty(),
            BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);

    public static Ritual get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(Ritual::load, Ritual::new, "stalkermod_ritual");
    }

    private static Ritual load(CompoundTag tag) {
        Ritual r = new Ritual();
        r.banished = tag.getBoolean("banished");
        if (tag.contains("center")) r.center = BlockPos.of(tag.getLong("center"));
        return r;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("banished", banished);
        if (center != null) tag.putLong("center", center.asLong());
        return tag;
    }

    public boolean banished() { return banished; }
    public boolean active() { return center != null; }

    public void reset(ServerLevel level) {
        if (active()) fail(level);
        banished = false;
        setDirty();
    }

    private static boolean nightTime(ServerLevel level) {
        long t = level.getDayTime() % 24000L;
        return t >= 13000 && t < 23000;
    }

    public boolean start(ServerLevel level, ServerPlayer p, BlockPos at) {
        String error = null;
        if (banished) error = "msg.stalkermod.already";
        else if (active()) error = "msg.stalkermod.busy";
        else if (level.dimension() != Level.OVERWORLD || !level.canSeeSky(at)) error = "msg.stalkermod.sky";
        else if (!nightTime(level)) error = "msg.stalkermod.night";
        else if (level.getDifficulty() == Difficulty.PEACEFUL) error = "msg.stalkermod.peaceful";
        if (error != null) {
            p.displayClientMessage(Component.translatable(error), true);
            return false;
        }
        level.getEntities(StalkerMod.STALKER.get(), e -> true).forEach(StalkerEntity::discard);
        center = at.immutable();
        running = true;
        phase = 1;
        charge = stun = empty = strikeTicks = spawnFailureTicks = 0;
        strikeTarget = null;
        health = StalkerEntity.MAX_HEALTH;
        boss = null;
        setDirty();
        level.setWeatherParameters(0, 12000, true, true);
        announce(level, "msg.stalkermod.start");
        return true;
    }

    public void tick(ServerLevel level) {
        if (center == null) return;
        if (!running) {
            // The server stopped mid-fight. Wait until the circle is loaded, then return the seal.
            if (level.isPositionEntityTicking(center)) fail(level);
            return;
        }
        if (boss != null && boss.isDeadOrDying()) {
            win(level);
            return;
        }
        List<ServerPlayer> near = level.getPlayers(p -> p.isAlive() && !p.isSpectator()
                && p.distanceToSqr(center.getCenter()) < 32 * 32);
        empty = near.isEmpty() ? empty + 1 : 0;
        if (empty > 100 || !nightTime(level) || level.getDifficulty() == Difficulty.PEACEFUL) {
            fail(level);
            return;
        }
        if (near.isEmpty()) {
            bar.removeAllPlayers();
            return;
        }
        if (boss == null || boss.isRemoved()) {
            spawnBoss(level);
            if (boss == null) {
                if (++spawnFailureTicks > 200) fail(level);
                return;
            }
            spawnFailureTicks = 0;
        }
        health = boss.getHealth();

        boolean inCircle = near.stream().anyMatch(p -> Math.abs(p.getY() - center.getY()) <= 4
                && Math.hypot(p.getX() - center.getX() - 0.5, p.getZ() - center.getZ() - 0.5) <= 7);
        if (phase == 3) tickStrike(level);

        if (stun > 0) {
            stun--;
            boolean phaseDone = health <= floor() + 0.5F;
            if (stun == 0 || phaseDone) {
                stun = 0;
                charge = 0;
                if (phaseDone && phase < 3) phase++;
                boss.setStunned(false);
                sound(level, StalkerMod.ROAR.get(), 4.0F);
                if (phase == 3) beginStrike(level, near);
            }
        } else {
            charge = inCircle ? charge + 1 : Math.max(0, charge - 2);
            if (charge >= FULL_CHARGE) {
                stun = STUN_TICKS;
                boss.setStunned(true);
                sound(level, SoundEvents.BEACON_ACTIVATE, 3.0F);
            }
            if (phase == 3 && strikeTicks == 0 && level.getGameTime() % 160 == 0) beginStrike(level, near);
        }

        if (level.getGameTime() % 4 == 0) {
            for (int i = 0; i < 32; i++) {
                double a = Math.PI * 2 * i / 32;
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, center.getX() + 0.5 + Math.cos(a) * 7,
                        center.getY() + 0.1, center.getZ() + 0.5 + Math.sin(a) * 7, 1, 0, 0, 0, 0);
            }
            level.sendParticles(ParticleTypes.ENCHANT, center.getX() + 0.5, center.getY() + 1.5, center.getZ() + 0.5,
                    4 + charge / 30, 0.3, 0.5, 0.3, 0.5);
        }

        bar.setName(Component.translatable(stun > 0 ? "bar.stalkermod.stunned" : "bar.stalkermod.charge", phase));
        bar.setProgress(stun > 0 ? Math.max(0, Math.min(1, health / StalkerEntity.MAX_HEALTH)) : (float) charge / FULL_CHARGE);
        bar.setColor(stun > 0 ? BossEvent.BossBarColor.WHITE : BossEvent.BossBarColor.RED);
        for (ServerPlayer p : List.copyOf(bar.getPlayers())) if (!near.contains(p)) bar.removePlayer(p);
        near.forEach(bar::addPlayer);
    }

    /** Lowest health the stalker can reach in the current phase. */
    public float floor() {
        return Math.max(0, StalkerEntity.MAX_HEALTH - phase * StalkerEntity.MAX_HEALTH / 3.0F - (phase == 3 ? 1 : 0));
    }

    public int phase() { return phase; }
    public BlockPos center() { return center; }

    private void spawnBoss(ServerLevel level) {
        // Try several points around the arena; never place the boss inside terrain, water or lava.
        for (int attempt = 0; attempt < 24; attempt++) {
            double a = level.random.nextDouble() * Math.PI * 2;
            int radius = 11 + level.random.nextInt(6);
            BlockPos column = center.offset((int) Math.round(Math.cos(a) * radius), 0,
                    (int) Math.round(Math.sin(a) * radius));
            BlockPos pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (!level.getWorldBorder().isWithinBounds(pos) || !level.getBlockState(pos.below()).isSolidRender(level, pos.below())
                    || !level.getBlockState(pos).getFluidState().isEmpty()) continue;
            StalkerEntity candidate = StalkerMod.STALKER.get().create(level);
            if (candidate == null) return;
            candidate.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
            if (!level.noCollision(candidate, candidate.getBoundingBox())) {
                candidate.discard();
                continue;
            }
            candidate.haunt(null, StalkerEntity.Mode.BOSS, null);
            candidate.setHealth(health);
            if (level.addFreshEntity(candidate)) {
                boss = candidate;
                stun = 0;
                return;
            }
            candidate.discard();
        }
    }

    /** Phase three telegraphs a targeted ground burst before dealing real damage. */
    private void beginStrike(ServerLevel level, List<ServerPlayer> players) {
        ServerPlayer target = players.stream().filter(p -> !p.isCreative() && !p.isSpectator())
                .min((a, b) -> Double.compare(a.distanceToSqr(center.getCenter()), b.distanceToSqr(center.getCenter())))
                .orElse(null);
        if (target == null) return;
        strikeTarget = target.blockPosition().immutable();
        strikeTicks = 24;
        sound(level, SoundEvents.BEACON_ACTIVATE, 1.5F);
    }

    private void tickStrike(ServerLevel level) {
        if (strikeTicks <= 0 || strikeTarget == null) return;
        strikeTicks--;
        double x = strikeTarget.getX() + 0.5;
        double y = strikeTarget.getY() + 0.15;
        double z = strikeTarget.getZ() + 0.5;
        if (strikeTicks > 0) {
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, y, z, 5, 0.65, 0.05, 0.65, 0.01);
            if (strikeTicks % 6 == 0) sound(level, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, 0.7F);
            return;
        }
        level.sendParticles(ParticleTypes.EXPLOSION, x, y + 0.5, z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.SOUL, x, y + 0.5, z, 35, 1.2, 0.5, 1.2, 0.08);
        for (ServerPlayer player : level.getPlayers(p -> p.isAlive() && !p.isSpectator()
                && Math.abs(p.getY() - strikeTarget.getY()) <= 3
                && p.distanceToSqr(x, p.getY(), z) <= 2.8 * 2.8)) {
            player.hurt(level.damageSources().magic(), 8.0F);
            player.knockback(0.8, player.getX() - x, player.getZ() - z);
        }
        strikeTarget = null;
    }


    private void end() {
        bar.removeAllPlayers();
        center = null;
        boss = null;
        strikeTarget = null;
        strikeTicks = 0;
        spawnFailureTicks = 0;
        running = false;
        setDirty();
    }

    private void fail(ServerLevel level) {
        if (boss != null && !boss.isRemoved()) boss.discard();
        ItemEntity seal = new ItemEntity(level, center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5,
                new ItemStack(StalkerMod.SEAL.get()));
        seal.setUnlimitedLifetime();
        seal.setGlowingTag(true);
        level.addFreshEntity(seal);
        announce(level, "msg.stalkermod.failed");
        end();
    }

    private void win(ServerLevel level) {
        level.sendParticles(ParticleTypes.SOUL, boss.getX(), boss.getY() + 1, boss.getZ(), 200, 1, 2, 1, 0.1);
        ItemEntity reward = new ItemEntity(level, center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5,
                new ItemStack(Items.DIAMOND, 5));
        reward.setUnlimitedLifetime();
        level.addFreshEntity(reward);
        banished = true;
        level.setDayTime((level.getDayTime() / 24000L + 1) * 24000L);
        level.setWeatherParameters(12000, 0, false, false);
        sound(level, SoundEvents.BEACON_DEACTIVATE, 4.0F);
        announce(level, "msg.stalkermod.won");
        end();
    }

    private void sound(ServerLevel level, net.minecraft.sounds.SoundEvent s, float volume) {
        level.playSound(null, center, s, SoundSource.HOSTILE, volume, 1.0F);
    }

    private static void announce(ServerLevel level, String key) {
        level.getServer().getPlayerList().broadcastSystemMessage(Component.translatable(key), false);
    }
}
