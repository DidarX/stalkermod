package com.erlan.stalker;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.common.Tags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

public class StalkerEntity extends Monster implements GeoEntity {
    public enum Mode { WATCH, KNOCK, CHASE, EYES, WINDOW, BOSS }
    public int knocks;
    public static final float MAX_HEALTH = 300.0F;

    private static final EntityDataAccessor<Integer> MODE = SynchedEntityData.defineId(StalkerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> CRAWL = SynchedEntityData.defineId(StalkerEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Boolean> STUNNED = SynchedEntityData.defineId(StalkerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final RawAnimation STUN = RawAnimation.begin().thenLoop("animation.stalker.stunned");

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.stalker.idle");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("animation.stalker.run");
    private static final RawAnimation CRAWLING = RawAnimation.begin().thenLoop("animation.stalker.crawl");
    private static final RawAnimation KNOCKING = RawAnimation.begin().thenLoop("animation.stalker.knock");
    private static final RawAnimation WINDOW_HIT = RawAnimation.begin().thenLoop("animation.stalker.window");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private Player victim;
    private BlockPos door;
    private int timer, stare, lastSmashTick = -1000;
    // The stalker remembers the last position where it actually saw its target.
    // This prevents wall-hacks while still allowing a short, believable search.
    private Vec3 lastKnownTargetPos;
    private int lostSightTicks;
    private int repathCooldown;
    // Detects navigation that is active but makes no meaningful progress.
    private Vec3 lastNavigationCheckPos;
    private int navigationStuckTicks;
    private int navigationRecoveryAttempts;

    public StalkerEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        setMaxUpStep(1.0F);
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 14)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.FOLLOW_RANGE, 64);
    }

    public void haunt(Player player, Mode mode, BlockPos doorPos) {
        victim = player;
        door = doorPos;
        lastKnownTargetPos = player == null ? null : player.position();
        setMode(mode);
    }

    public void setStunned(boolean value) {
        entityData.set(STUNNED, value);
        if (value) entityData.set(CRAWL, false);
        getNavigation().stop();
    }

    public boolean isStunned() { return entityData.get(STUNNED); }

    public Mode mode() { return Mode.values()[entityData.get(MODE)]; }
    private void setMode(Mode m) {
        entityData.set(MODE, m.ordinal());
        timer = 0;
        stare = 0;
        lostSightTicks = 0;
        repathCooldown = 0;
        navigationStuckTicks = 0;
        navigationRecoveryAttempts = 0;
        lastNavigationCheckPos = position();
        getNavigation().stop();
        if (victim != null) lastKnownTargetPos = victim.position();
    }
    public boolean isCrawlingLow() { return entityData.get(CRAWL); }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(MODE, 0);
        entityData.define(CRAWL, false);
        entityData.define(STUNNED, false);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (CRAWL.equals(key) || STUNNED.equals(key)) refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        // The slumped model reaches far forward, so the hitbox must be wide to be hittable.
        if (isStunned()) return EntityDimensions.fixed(3.0F, 2.2F);
        return isCrawlingLow() ? EntityDimensions.fixed(0.6F, 0.9F) : super.getDimensions(pose);
    }

    @Override
    protected float getStandingEyeHeight(Pose pose, EntityDimensions size) {
        return size.height * 0.85F;
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        GroundPathNavigation nav = new GroundPathNavigation(this, level);
        nav.setCanOpenDoors(true);
        return nav;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(1, new OpenDoorGoal(this, false));
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        breathe();
        if (mode() == Mode.BOSS) {
            timer++;
            boss();
            return;
        }
        // Spawned with an egg or /summon: pick the nearest player.
        if (victim == null) victim = level().getNearestPlayer(this, 48);
        if (victim == null || !victim.isAlive() || victim.level() != level() || victim.isSpectator()
                || (victim.isCreative() && mode() == Mode.CHASE)) {
            vanish(false);
            return;
        }
        timer++;
        switch (mode()) {
            case WATCH -> watch();
            case KNOCK -> knock();
            case CHASE -> chase();
            case EYES -> eyes();
            case WINDOW -> window();
            case BOSS -> {}
        }
    }

    private void watch() {
        getNavigation().stop();
        face(victim.position());
        Vec3 toMe = getEyePosition().subtract(victim.getEyePosition()).normalize();
        boolean seen = victim.getViewVector(1).dot(toMe) > 0.96 && victim.hasLineOfSight(this);
        stare = seen ? stare + 1 : 0;
        if (stare == 1) play(SoundEvents.AMBIENT_CAVE.value(), 1.0F, 0.6F);
        if (distanceTo(victim) < 9 && !victim.isCreative()) startChase();
        else if (stare > 60) {
            // Stared at for 3 seconds: either vanishes or rushes the player.
            if (victim.isCreative() || random.nextBoolean()) vanish(true);
            else {
                startChase();
                timer = 20; // only half a second of roaring before the run
            }
        }
        else if (timer > 900) vanish(false);
    }

    /** Only two white eyes in the dark: harmless, gone as soon as you really look or come closer. */
    private void eyes() {
        face(victim.position());
        Vec3 toMe = getEyePosition().subtract(victim.getEyePosition()).normalize();
        boolean seen = victim.getViewVector(1).dot(toMe) > 0.97 && victim.hasLineOfSight(this);
        stare = seen ? stare + 1 : 0;
        if (stare > 20 || distanceTo(victim) < 10 || timer > 600) {
            if (victim instanceof ServerPlayer p) Haunting.footsteps(p);
            discard();
        }
    }

    private void knock() {
        BlockState state = door == null ? null : level().getBlockState(door);
        if (state == null || !(state.getBlock() instanceof DoorBlock)) {
            startChase();
            return;
        }
        getNavigation().stop();
        face(Vec3.atCenterOf(door));
        // Hits line up with the 1.6 s knock animation.
        int beat = timer % 32;
        if (beat == 3 || beat == 13 || beat == 24) {
            level().playSound(null, door, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, SoundSource.HOSTILE, 1.0F, 0.7F);
        }
        if (state.getValue(DoorBlock.OPEN)) startChase();
        else if (timer > 200) {
            // Ignored: move to another door; after the third time give up and leave a page.
            if (knocks < 2 && victim instanceof ServerPlayer p) {
                Haunting.knockAgain(p, knocks + 1, door);
                vanish(false);
            } else {
                vanish(true);
            }
        }
    }

    private void startChase() {
        setMode(Mode.CHASE);
        play(StalkerMod.ROAR.get(), 4.0F, 1.0F);
        if (StalkerMod.WEATHER.get() && level() instanceof ServerLevel server) {
            server.setWeatherParameters(0, 2400, true, true);
        }
    }

    /**
     * The stalker only tracks a player it can currently see. If line of sight is
     * broken, it follows the last observed position for a short search window
     * instead of continuously knowing the player's position through walls.
     */
    private void chase() {
        boolean canSeeTarget = hasLineOfSight(victim);
        if (canSeeTarget) {
            lastKnownTargetPos = victim.position();
            lostSightTicks = 0;
            getLookControl().setLookAt(victim, 60, 60);
        } else {
            lostSightTicks++;
            if (lastKnownTargetPos != null) getLookControl().setLookAt(lastKnownTargetPos.x, lastKnownTargetPos.y, lastKnownTargetPos.z, 60, 60);
        }

        // Give the player a brief chance to break line of sight and escape.
        if (lostSightTicks > 100) {
            vanish(true);
            return;
        }
        if (timer < 30) {
            getNavigation().stop();
            if (canSeeTarget) face(victim.position());
            return;
        }

        if (repathCooldown > 0) repathCooldown--;
        Vec3 destination = canSeeTarget || lastKnownTargetPos == null ? victim.position() : lastKnownTargetPos;
        monitorNavigationProgress(destination);
        if (navigationRecoveryAttempts >= 3) {
            // Repeatedly failing to make progress is safer than pushing through walls
            // or teleporting to the target. End this encounter cleanly.
            vanish(true);
            return;
        }
        if (repathCooldown == 0) {
            updateCrawl(destination);
            getNavigation().moveTo(destination.x, destination.y, destination.z, isCrawlingLow() ? 1.4 : 1.7);
            repathCooldown = 10;
        }
        // If it reaches the last seen position without finding the player, stop
        // and search there; do not steer toward the player's hidden live position.
        if (!canSeeTarget && lastKnownTargetPos != null
                && distanceToSqr(lastKnownTargetPos) < 2.25 && lostSightTicks > 20) {
            getNavigation().stop();
        }
        if (canSeeTarget) smash();
        if (canSeeTarget && timer % 20 == 0) {
            victim.playNotifySound(SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 1.0F, 1.2F);
            victim.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 60, 0, false, false));
        }
        if (canSeeTarget && distanceTo(victim) < 2.2 && !victim.isCreative()) {
            // The client shows the face when it hears this sound.
            victim.playNotifySound(StalkerMod.SCREAM.get(), SoundSource.HOSTILE, 2.0F, 1.0F);
            doHurtTarget(victim);
            vanish(true);
        } else if (timer > 600) {
            vanish(true);
        }
    }

    /**
     * Detects a path that remains active while the entity is effectively stationary.
     * Recovery is deliberately limited: stop and request a fresh path rather than
     * teleporting or repeatedly trying to destroy arbitrary terrain.
     */
    private void monitorNavigationProgress(Vec3 destination) {
        if (destination == null) return;

        // Reaching the search point is success, even if the player is still hidden.
        // Do not count a completed path as a failure when the destination is nearby.
        if (position().distanceToSqr(destination) < 2.25) {
            navigationStuckTicks = 0;
            navigationRecoveryAttempts = 0;
            lastNavigationCheckPos = position();
            return;
        }

        if (lastNavigationCheckPos == null) lastNavigationCheckPos = position();
        boolean madeProgress = position().distanceToSqr(lastNavigationCheckPos) >= 0.04;
        if (madeProgress) {
            navigationStuckTicks = 0;
            navigationRecoveryAttempts = 0;
            lastNavigationCheckPos = position();
            return;
        }

        // A path can fail immediately (isDone) when a door, corner or narrow
        // passage is not navigable. Count that no-path state too; otherwise the
        // old logic reset the recovery counter every tick and never gave up.
        if (getNavigation().isDone() || !madeProgress) navigationStuckTicks++;
        if (navigationStuckTicks >= 40) {
            navigationStuckTicks = 0;
            navigationRecoveryAttempts++;
            lastNavigationCheckPos = position();
            getNavigation().stop();
            repathCooldown = 0;
        }
    }

    /** Breathing is heard only close by, and faster while it hunts. */
    private void breathe() {
        if (mode() == Mode.EYES || mode() == Mode.WINDOW) return;
        boolean hunting = mode() == Mode.CHASE || mode() == Mode.BOSS;
        if (tickCount % (hunting ? 40 : 70) == 5) play(StalkerMod.BREATH.get(), 0.8F, hunting ? 1.25F : 1.0F);
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        boolean hunting = mode() == Mode.CHASE || mode() == Mode.BOSS;
        playSound(StalkerMod.STEP.get(), hunting ? 1.8F : 0.6F, 0.9F + random.nextFloat() * 0.2F);
    }

    private void boss() {
        Ritual ritual = Ritual.get((ServerLevel) level());
        BlockPos center = ritual.center();
        if (center == null) { discard(); return; }
        if (isStunned()) { getNavigation().stop(); return; }
        victim = level().getNearestPlayer(center.getX(), center.getY(), center.getZ(), 32,
                e -> e instanceof Player p && p.isAlive() && !p.isCreative() && !p.isSpectator());
        if (victim == null) { getNavigation().stop(); return; }
        // Never wanders off and never gets stuck far away.
        if (distanceToSqr(center.getCenter()) > 28 * 28) teleportTo(center.getX() + 10.5, center.getY() + 1, center.getZ() + 0.5);
        getLookControl().setLookAt(victim, 60, 60);
        if (timer % 5 == 0) {
            updateCrawl();
            getNavigation().moveTo(victim, 1.0 + 0.2 * ritual.phase());
        }
        smash();
        if (timer % 30 == 0 && distanceTo(victim) < 2.5) {
            victim.hurt(damageSources().mobAttack(this), 4 + 2 * ritual.phase());
            victim.knockback(1.0, getX() - victim.getX(), getZ() - victim.getZ());
        }
        if (ritual.phase() >= 2 && timer % 40 == 0) {
            victim.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 60, 0, false, false));
        }
    }

    /** Break only cheap, non-container obstacles directly in front of the stalker. */
    private void smash() {
        if (!StalkerMod.BREAK_BLOCKS.get() || !level().getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return;
        if (victim == null || !victim.isAlive() || tickCount - lastSmashTick < 8) return;
        Vec3 dir = victim.position().subtract(position()).multiply(1, 0, 1).normalize();
        if (dir.lengthSqr() < 1.0E-4) return;
        AABB front = getBoundingBox().move(dir.scale(0.75)).inflate(0.08, 0.0, 0.08);
        int broken = 0;
        for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(front.minX), Mth.floor(front.minY + 0.1), Mth.floor(front.minZ),
                Mth.floor(front.maxX), Mth.floor(front.maxY - 0.05), Mth.floor(front.maxZ))) {
            BlockState state = level().getBlockState(pos);
            // Never destroy inventories, machines, command blocks, protected/high-resistance blocks or fluids.
            if (state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty()
                    || state.getDestroySpeed(level(), pos) < 0 || state.getDestroySpeed(level(), pos) > 3.0F) continue;
            boolean breakable = state.is(BlockTags.LEAVES) || state.is(BlockTags.WOODEN_DOORS)
                    || state.is(BlockTags.PLANKS) || state.is(BlockTags.WOODEN_FENCES)
                    || state.is(Tags.Blocks.GLASS) || state.is(Tags.Blocks.GLASS_PANES);
            if (breakable && level().destroyBlock(pos, true, this) && ++broken >= 2) break;
        }
        if (broken > 0) lastSmashTick = tickCount;
    }

    /** Only the arm is rendered, slapping the window of a sleeping player. */
    public void atWindow(BlockPos glass) {
        door = glass;
        noPhysics = true;
        setNoGravity(true);
    }

    private void window() {
        if (door == null) { discard(); return; }
        setDeltaMovement(Vec3.ZERO);
        if (timer % 24 == 10) level().playSound(null, door, SoundEvents.GLASS_HIT, SoundSource.HOSTILE, 3.0F, 0.6F);
        if (timer == 12 && victim.isSleeping()) victim.stopSleepInBed(true, true);
        if (timer > 120) discard();
    }

    /** Stands up only when there is room; crawls under low ceilings and through doorways. */
    private void updateCrawl() {
        updateCrawl(victim == null ? position() : victim.position());
    }

    private void updateCrawl(Vec3 targetPosition) {
        Vec3 dir = targetPosition.subtract(position()).multiply(1, 0, 1).normalize();
        boolean low = !fitsStanding(position(), 0) || !fitsStanding(position().add(dir), maxUpStep() + 0.01);
        entityData.set(CRAWL, low);
    }

    private boolean fitsStanding(Vec3 p, double fromY) {
        // The registered standing hitbox is 0.7 x 3.8. Check the full volume
        // from the feet upward; starting at y + 1.05 incorrectly ignored the
        // lower half of the body and could allow standing inside a block.
        AABB box = new AABB(p.x - 0.35, p.y + fromY, p.z - 0.35,
                p.x + 0.35, p.y + 3.8, p.z + 0.35);
        return level().noCollision(this, box);
    }

    private void face(Vec3 target) {
        float yaw = (float) (Math.atan2(target.z - getZ(), target.x - getX()) * 180 / Math.PI) - 90;
        setYRot(yaw);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
    }

    private void play(SoundEvent sound, float volume, float pitch) {
        level().playSound(null, blockPosition(), sound, SoundSource.HOSTILE, volume, pitch);
    }

    private void vanish(boolean leavePage) {
        if (level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1, getZ(), 40, 0.3, 0.8, 0.3, 0.01);
            if (leavePage) {
                // Drop next to the victim when the stalker is far or behind a door, so it can be found.
                Vec3 at = mode() == Mode.WATCH ? position() : victim.position();
                ItemEntity page = new ItemEntity(server, at.x, at.y + 0.5, at.z, new ItemStack(StalkerMod.PAGE.get()));
                page.setGlowingTag(true);
                page.setUnlimitedLifetime();
                server.addFreshEntity(page);
            }
        }
        play(SoundEvents.ENDERMAN_TELEPORT, 0.8F, 0.4F);
        if (leavePage && victim instanceof ServerPlayer p) Haunting.footsteps(p);
        discard();
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (mode() == Mode.EYES || mode() == Mode.WINDOW || mode() == Mode.BOSS || !stack.is(StalkerMod.SEAL.get())) return InteractionResult.PASS;
        if (!level().isClientSide) {
            Haunting.protect(player);
            if (!player.isCreative()) stack.shrink(1);
            player.displayClientMessage(Component.translatable("msg.stalkermod.banished"), false);
            victim = player;
            vanish(false);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurt(source, amount);
        if (mode() == Mode.BOSS) {
            if (level().isClientSide || !(source.getEntity() instanceof Player)) return false;
            if (!isStunned()) {
                play(SoundEvents.SHIELD_BLOCK, 1.0F, 0.6F);
                return false;
            }
            Ritual ritual = Ritual.get((ServerLevel) level());
            if (ritual.center() == null) return false;
            // More players, less damage each, so the fight stays a fight.
            long players = level().players().stream().filter(p -> p.distanceTo(this) < 32 && !p.isSpectator()).count();
            float cap = getHealth() - ritual.floor();
            return cap > 0 && super.hurt(source, Math.min(cap, amount / (float) Math.sqrt(Math.max(1, players))));
        }
        if (!level().isClientSide && source.getEntity() instanceof Player p && mode() != Mode.CHASE && mode() != Mode.EYES && mode() != Mode.WINDOW) {
            victim = p;
            startChase();
        }
        return false;
    }

    @Override public boolean shouldBeSaved() { return false; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 3, state -> {
            if (isStunned()) return state.setAndContinue(STUN);
            if (mode() == Mode.WINDOW) return state.setAndContinue(WINDOW_HIT);
            if (isCrawlingLow()) return state.setAndContinue(CRAWLING);
            if (mode() == Mode.KNOCK) return state.setAndContinue(KNOCKING);
            if ((mode() == Mode.CHASE || mode() == Mode.BOSS) && state.isMoving()) return state.setAndContinue(RUN);
            return state.setAndContinue(IDLE);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }
}
