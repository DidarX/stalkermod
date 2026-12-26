package com.erlan.stalker;

import net.minecraft.world.Difficulty;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.server.ServerStoppedEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Decides when and how the stalker shows up. */
public class Haunting {
    private int countdown = -1;
    private long rolledDay = -1;
    private boolean activeNight;

    private static final Map<UUID, Long> AMBIENCE = new HashMap<>();
    private static final Map<UUID, Integer> STEPS = new HashMap<>();
    private static final Map<UUID, Knock> KNOCKS = new HashMap<>();
    private record Knock(int knocks, BlockPos lastDoor, long at) {}

    public static void footsteps(ServerPlayer p) { STEPS.put(p.getUUID(), 100); }

    public static void knockAgain(ServerPlayer p, int knocks, BlockPos lastDoor) {
        KNOCKS.put(p.getUUID(), new Knock(knocks, lastDoor, p.level().getGameTime() + 160));
    }

    private static void followUps(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            Integer t = STEPS.get(p.getUUID());
            if (t != null) {
                // Wait 3 s, then four steps coming from behind.
                if (t <= 40 && t % 10 == 0 && t > 0) {
                    Vec3 behind = p.position().subtract(p.getViewVector(1).multiply(1, 0, 1).normalize().scale(1 + t / 10.0));
                    level.playSound(null, behind.x, behind.y, behind.z, StalkerMod.STEP.get(), SoundSource.HOSTILE, 1.0F, 1.0F);
                }
                if (t <= 0) STEPS.remove(p.getUUID()); else STEPS.put(p.getUUID(), t - 1);
            }
            Knock k = KNOCKS.get(p.getUUID());
            if (k != null && level.getGameTime() >= k.at()) {
                KNOCKS.remove(p.getUUID());
                if (level.isNight() && !isProtected(p) && level.getEntities(StalkerMod.STALKER.get(), s -> true).isEmpty()
                        && !tryKnock(level, p, k.knocks(), k.lastDoor())) {
                    tryKnock(level, p, k.knocks(), null);
                }
            }
        }
    }

    @SubscribeEvent
    public void stopped(ServerStoppedEvent e) {
        AMBIENCE.clear();
        STEPS.clear();
        KNOCKS.clear();
        countdown = -1;
        rolledDay = -1;
        weatherDay = -1;
        weatherAt = -1;
    }

    @SubscribeEvent
    public void loggedOut(PlayerEvent.PlayerLoggedOutEvent e) {
        forget(e.getEntity());
    }

    @SubscribeEvent
    public void died(LivingDeathEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) forget(p);
    }

    /** Nothing scheduled for this player survives death or leaving. */
    private static void forget(Player p) {
        STEPS.remove(p.getUUID());
        KNOCKS.remove(p.getUUID());
    }

    @SubscribeEvent
    public void tick(TickEvent.LevelTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.level instanceof ServerLevel level)) return;
        if (level.dimension() != Level.OVERWORLD) return;
        followUps(level);
        Ritual ritual = Ritual.get(level);
        ritual.tick(level);
        if (ritual.banished() || ritual.active() || level.getDifficulty() == Difficulty.PEACEFUL) {
            KNOCKS.clear();
            return;
        }
        weather(level);
        if (!level.isNight()) return;
        long day = level.getDayTime() / 24000L;
        if (day != rolledDay) {
            rolledDay = day;
            activeNight = level.random.nextDouble() < StalkerMod.NIGHT_CHANCE.get();
        }
        if (!activeNight) return;
        ambience(level);
        if (countdown < 0) countdown = delay(level.random);
        if (countdown-- > 0) return;
        countdown = delay(level.random);

        if (!level.getEntities(StalkerMod.STALKER.get(), s -> true).isEmpty()) return;
        var players = level.players().stream()
                .filter(p -> !p.isCreative() && !p.isSpectator() && !isProtected(p)).toList();
        if (players.isEmpty()) return;
        ServerPlayer p = players.get(level.random.nextInt(players.size()));
        if (tryKnock(level, p, 0, null)) return;
        boolean onlyEyes = level.random.nextInt(4) == 0;
        if (!onlyEyes && tryTree(level, p)) return;
        tryWatch(level, p, onlyEyes ? StalkerEntity.Mode.EYES : StalkerEntity.Mode.WATCH);
    }

    private long weatherDay = -1;
    private long weatherAt;

    /** Once a day there is a chance that the stalker drags the night in early with a storm. */
    private void weather(ServerLevel level) {
        if (!StalkerMod.WEATHER.get() || level.players().stream().noneMatch(p -> !p.isCreative() && !isProtected(p))) return;
        long day = level.getDayTime() / 24000L;
        if (day != weatherDay) {
            weatherDay = day;
            weatherAt = level.random.nextFloat() < 0.25F ? 2000 + level.random.nextInt(8000) : -1;
        }
        long time = level.getDayTime() % 24000L;
        if (weatherAt >= 0 && time >= weatherAt && time < 12000) {
            weatherAt = -1;
            callNight(level);
        }
    }

    private static void callNight(ServerLevel level) {
        level.setDayTime(level.getDayTime() / 24000L * 24000L + 14000);
        level.setWeatherParameters(0, 6000, true, true);
        for (ServerPlayer p : level.players()) {
            p.playNotifySound(StalkerMod.ROAR.get(), SoundSource.HOSTILE, 0.6F, 0.6F);
        }
    }

    @SubscribeEvent
    public void sleeping(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p)) return;
        if (!p.isSleeping() || p.getSleepTimer() != 40 || isProtected(p) || p.getRandom().nextBoolean()) return;
        Ritual ritual = Ritual.get(p.serverLevel());
        if (ritual.banished() || ritual.active() || p.level().getDifficulty() == Difficulty.PEACEFUL) return;
        tryWindow(p.serverLevel(), p);
    }

    private static boolean tryWindow(ServerLevel level, ServerPlayer p) {
        // Only one stalker in the world at a time, also with two sleeping players.
        if (!level.getEntities(StalkerMod.STALKER.get(), e -> true).isEmpty()) return false;
        BlockPos c = p.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(c.offset(-7, 0, -7), c.offset(7, 3, 7))) {
            var state = level.getBlockState(pos);
            if (!state.is(Tags.Blocks.GLASS) && !state.is(Tags.Blocks.GLASS_PANES)) continue;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos out = pos.relative(d);
                if (!level.getBlockState(out).isAir() || !level.canSeeSky(out)) continue;
                if (out.distSqr(c) <= pos.distSqr(c)) continue;
                StalkerEntity s = StalkerMod.STALKER.get().create(level);
                if (s == null) return false;
                // Shoulder level with the window, hand reaching the glass; the arm sits to one side of the body.
                float yaw = d.getOpposite().toYRot();
                Direction right = d.getOpposite().getClockWise();
                double x = pos.getX() + 0.5 + d.getStepX() * 3.2 - right.getStepX() * 0.4;
                double z = pos.getZ() + 0.5 + d.getStepZ() * 3.2 - right.getStepZ() * 0.4;
                s.moveTo(x, pos.getY() + 0.5 - 3.25, z, yaw, 0);
                s.setYBodyRot(yaw);
                s.setYHeadRot(yaw);
                s.haunt(p, StalkerEntity.Mode.WINDOW, null);
                s.atWindow(pos.immutable());
                level.addFreshEntity(s);
                return true;
            }
        }
        return false;
    }

    /** A spot just behind a tree trunk, shifted sideways so the stalker peeks out. */
    private static boolean tryTree(ServerLevel level, ServerPlayer p) {
        for (int i = 0; i < 600; i++) {
            BlockPos log = p.blockPosition().offset(level.random.nextInt(57) - 28, level.random.nextInt(5) - 1,
                    level.random.nextInt(57) - 28);
            if (!level.getBlockState(log).is(BlockTags.LOGS)) continue;
            Vec3 away = Vec3.atCenterOf(log).subtract(p.position()).multiply(1, 0, 1);
            if (away.length() < 14) continue;
            away = away.normalize();
            double side = level.random.nextBoolean() ? 0.6 : -0.6;
            double x = log.getX() + 0.5 + away.x - away.z * side;
            double z = log.getZ() + 0.5 + away.z + away.x * side;
            BlockPos at = BlockPos.containing(x, log.getY(), z);
            while (at.getY() > log.getY() - 5 && level.getBlockState(at.below()).getCollisionShape(level, at.below()).isEmpty()) at = at.below();
            if (!standable(level, at)) continue;
            StalkerEntity s = StalkerMod.STALKER.get().create(level);
            if (s == null) return false;
            s.moveTo(x, at.getY(), z, 0, 0);
            s.haunt(p, StalkerEntity.Mode.WATCH, null);
            level.addFreshEntity(s);
            return true;
        }
        return false;
    }

    /** Each player hears their own sounds every 40-90 s, so two friends do not spam each other. */
    private static void ambience(ServerLevel level) {
        long now = level.getGameTime();
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || isProtected(p)) continue;
            Long next = AMBIENCE.get(p.getUUID());
            if (next != null && now < next && next - now <= 1800) continue;
            if (next != null) p.playNotifySound(StalkerMod.AMBIENT.get(), SoundSource.AMBIENT, 1.0F, 1.0F);
            AMBIENCE.put(p.getUUID(), now + 800 + level.random.nextInt(1000));
        }
    }

    private static int delay(RandomSource random) {
        int min = StalkerMod.MIN_DELAY.get();
        int max = Math.max(min, StalkerMod.MAX_DELAY.get());
        return (min + random.nextInt(max - min + 1)) * 20;
    }

    private static boolean tryKnock(ServerLevel level, ServerPlayer p, int knocks, BlockPos skip) {
        BlockPos center = p.blockPosition();
        if (level.canSeeSky(center.above())) return false;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-10, -2, -10), center.offset(10, 2, 10))) {
            if (pos.equals(skip)) continue;
            var state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof DoorBlock) || state.getValue(DoorBlock.OPEN)
                    || state.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER) continue;
            Direction facing = state.getValue(DoorBlock.FACING);
            BlockPos a = pos.relative(facing);
            BlockPos b = pos.relative(facing.getOpposite());
            // The outside is the side farther from the player.
            BlockPos out = a.distSqr(center) > b.distSqr(center) ? a : b;
            if (standable(level, out)) {
                spawn(level, p, out, StalkerEntity.Mode.KNOCK, pos.immutable(), knocks);
                return true;
            }
        }
        return false;
    }

    private static boolean tryWatch(ServerLevel level, ServerPlayer p, StalkerEntity.Mode mode) {
        Vec3 look = p.getViewVector(1);
        double back = Math.atan2(-look.z, -look.x);
        for (int i = 0; i < 24; i++) {
            double angle = back + (level.random.nextDouble() - 0.5) * 2.5;
            double dist = 18 + level.random.nextInt(12);
            BlockPos column = BlockPos.containing(p.getX() + Math.cos(angle) * dist, p.getY(), p.getZ() + Math.sin(angle) * dist);
            BlockPos pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (Math.abs(pos.getY() - p.getY()) < 8 && standable(level, pos)) {
                spawn(level, p, pos, mode, null, 0);
                return true;
            }
        }
        return false;
    }

    private static boolean standable(ServerLevel level, BlockPos pos) {
        if (!level.getBlockState(pos.below()).isSolidRender(level, pos.below())) return false;
        for (int y = 0; y < 3; y++) {
            BlockPos at = pos.above(y);
            if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty() || !level.getFluidState(at).isEmpty()) return false;
        }
        return true;
    }

    private static void spawn(ServerLevel level, ServerPlayer p, BlockPos pos, StalkerEntity.Mode mode, BlockPos door, int knocks) {
        StalkerEntity s = StalkerMod.STALKER.get().create(level);
        if (s == null) return;
        s.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        s.haunt(p, mode, door);
        s.knocks = knocks;
        level.addFreshEntity(s);
    }

    public static void protect(Player p) {
        CompoundTag saved = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        saved.putLong("stalkerSafeUntil", p.level().getDayTime() + StalkerMod.SAFE_DAYS.get() * 24000L);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, saved);
    }

    private static boolean isProtected(Player p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getLong("stalkerSafeUntil") > p.level().getDayTime();
    }

    /** /stalker watch | knock  (operators), for testing without waiting for night. */
    @SubscribeEvent
    public void commands(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("stalker").requires(s -> s.hasPermission(2))
                .then(Commands.literal("watch").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    return report(c.getSource(), tryWatch(p.serverLevel(), p, StalkerEntity.Mode.WATCH));
                }))
                .then(Commands.literal("knock").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    return report(c.getSource(), tryKnock(p.serverLevel(), p, 0, null));
                }))
                .then(Commands.literal("ritual").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    ServerLevel level = p.serverLevel();
                    level.setDayTime(level.getDayTime() / 24000L * 24000L + 14000);
                    return Ritual.get(level).start(level, p, p.blockPosition()) ? 1 : 0;
                }))
                .then(Commands.literal("reset").executes(c -> {
                    ServerLevel level = c.getSource().getPlayerOrException().serverLevel();
                    Ritual.get(level).reset(level);
                    return 1;
                }))
                .then(Commands.literal("hut").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    ServerLevel level = p.serverLevel();
                    BlockPos ahead = p.blockPosition().relative(p.getDirection(), 8);
                    return report(c.getSource(), StalkerMod.HUT.get().place(NoneFeatureConfiguration.INSTANCE, level,
                            level.getChunkSource().getGenerator(), level.random, ahead));
                }))
                .then(Commands.literal("tree").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    return report(c.getSource(), tryTree(p.serverLevel(), p));
                }))
                .then(Commands.literal("window").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    return report(c.getSource(), tryWindow(p.serverLevel(), p));
                }))
                .then(Commands.literal("night").executes(c -> {
                    callNight(c.getSource().getPlayerOrException().serverLevel());
                    return 1;
                }))
                .then(Commands.literal("eyes").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    return report(c.getSource(), tryWatch(p.serverLevel(), p, StalkerEntity.Mode.EYES));
                })));
    }

    private static int report(net.minecraft.commands.CommandSourceStack source, boolean ok) {
        if (!ok) source.sendFailure(Component.translatable("msg.stalkermod.no_place"));
        return ok ? 1 : 0;
    }
}
