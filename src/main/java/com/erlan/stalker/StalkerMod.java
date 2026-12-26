package com.erlan.stalker;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.*;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import software.bernie.geckolib.GeckoLib;

@Mod(StalkerMod.ID)
public class StalkerMod {
    public static final String ID = "stalkermod";

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);

    public static final RegistryObject<EntityType<StalkerEntity>> STALKER = ENTITIES.register("stalker",
            () -> EntityType.Builder.of(StalkerEntity::new, MobCategory.MONSTER)
                    .sized(0.7F, 3.8F).clientTrackingRange(10).build("stalker"));

    public static final RegistryObject<Item> PAGE = ITEMS.register("page", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final RegistryObject<Item> SEAL = ITEMS.register("seal", () -> new SealItem(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> EGG = ITEMS.register("stalker_spawn_egg",
            () -> new ForgeSpawnEggItem(STALKER, 0x3a3436, 0x6b1220, new Item.Properties()));

    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, ID);
    public static final RegistryObject<SoundEvent> ROAR = sound("roar");
    public static final RegistryObject<SoundEvent> SCREAM = sound("scream");
    public static final RegistryObject<SoundEvent> BREATH = sound("breath");
    public static final RegistryObject<SoundEvent> STEP = sound("step");
    public static final RegistryObject<SoundEvent> AMBIENT = sound("ambient");

    private static RegistryObject<SoundEvent> sound(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ID, name)));
    }

    public static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(ForgeRegistries.FEATURES, ID);
    public static final RegistryObject<HutFeature> HUT = FEATURES.register("hut", HutFeature::new);

    public static final ForgeConfigSpec.BooleanValue WEATHER, BREAK_BLOCKS;
    public static final ForgeConfigSpec CONFIG;
    public static final ForgeConfigSpec.IntValue MIN_DELAY, MAX_DELAY, SAFE_DAYS;
    public static final ForgeConfigSpec.DoubleValue NIGHT_CHANCE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        MIN_DELAY = b.comment("Min seconds between hauntings").defineInRange("minDelay", 90, 10, 3600);
        MAX_DELAY = b.comment("Max seconds between hauntings").defineInRange("maxDelay", 240, 10, 3600);
        SAFE_DAYS = b.comment("Days of peace after using the seal").defineInRange("safeDays", 5, 1, 100);
        NIGHT_CHANCE = b.comment("Chance that the stalker is active on a given night").defineInRange("nightChance", 0.6, 0.0, 1.0);
        WEATHER = b.comment("Stalker can call night and storms").define("controlWeather", true);
        BREAK_BLOCKS = b.comment("Stalker can break up to two cheap wooden, glass or leaf obstacles per tick while chasing; block entities are protected").define("breakBlocks", true);
        CONFIG = b.build();
    }

    public StalkerMod() {
        GeckoLib.initialize();
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ENTITIES.register(bus);
        ITEMS.register(bus);
        SOUNDS.register(bus);
        FEATURES.register(bus);
        bus.addListener((EntityAttributeCreationEvent e) -> e.put(STALKER.get(), StalkerEntity.attributes().build()));
        bus.addListener(this::creativeTab);
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, CONFIG);
        MinecraftForge.EVENT_BUS.register(new Haunting());
    }

    private void creativeTab(BuildCreativeModeTabContentsEvent e) {
        if (e.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            e.accept(EGG.get());
            e.accept(PAGE.get());
            e.accept(SEAL.get());
        }
    }
}
