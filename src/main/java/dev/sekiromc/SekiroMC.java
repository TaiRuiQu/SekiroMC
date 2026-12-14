package dev.sekiromc;

import dev.sekiromc.combat.Duels;
import dev.sekiromc.entity.Soldier;
import dev.sekiromc.network.Packets;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;

public final class SekiroMC implements ModInitializer {
    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("sekiromc", path);
    }

    private static final ResourceKey<EntityType<?>> SOLDIER_KEY = ResourceKey.create(Registries.ENTITY_TYPE, id("soldier"));
    private static final ResourceKey<Item> BLADE_KEY = ResourceKey.create(Registries.ITEM, id("blade"));
    private static final ResourceKey<Item> EGG_KEY = ResourceKey.create(Registries.ITEM, id("soldier_spawn_egg"));
    private static final ResourceKey<EntityType<?>> ARCHER_KEY = ResourceKey.create(Registries.ENTITY_TYPE, id("archer"));
    private static final ResourceKey<Item> ARCHER_EGG_KEY = ResourceKey.create(Registries.ITEM, id("archer_spawn_egg"));

    public static final EntityType<Soldier> SOLDIER = EntityType.Builder.of(Soldier::new, MobCategory.CREATURE)
            .sized(.6f, 1.8f).eyeHeight(1.62f).clientTrackingRange(8).build(SOLDIER_KEY);
    public static final EntityType<Soldier> ARCHER = EntityType.Builder.of(Soldier::new, MobCategory.CREATURE)
            .sized(.64f, 1.8f).eyeHeight(1.62f).clientTrackingRange(10).updateInterval(1).build(ARCHER_KEY);
    public static final Item ARCHER_EGG = new SpawnEggItem(new Item.Properties().setId(ARCHER_EGG_KEY).spawnEgg(ARCHER));
    public static final Item BLADE = new Item(new Item.Properties().setId(BLADE_KEY).stacksTo(1));
    public static final Item EGG = new SpawnEggItem(new Item.Properties().setId(EGG_KEY).spawnEgg(SOLDIER));
    public static final SoundEvent SWING = SoundEvent.createVariableRangeEvent(id("swing"));
    public static final SoundEvent PARRY = SoundEvent.createVariableRangeEvent(id("deflect"));
    public static final SoundEvent CLASH = SoundEvent.createVariableRangeEvent(id("block"));
    public static final SoundEvent FINISH = SoundEvent.createVariableRangeEvent(id("finish"));

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.ENTITY_TYPE, SOLDIER_KEY, SOLDIER);
        Registry.register(BuiltInRegistries.ENTITY_TYPE, ARCHER_KEY, ARCHER);
        Registry.register(BuiltInRegistries.ITEM, ARCHER_EGG_KEY, ARCHER_EGG);
        Registry.register(BuiltInRegistries.ITEM, BLADE_KEY, BLADE);
        Registry.register(BuiltInRegistries.ITEM, EGG_KEY, EGG);
        Registry.register(BuiltInRegistries.SOUND_EVENT, id("swing"), SWING);
        Registry.register(BuiltInRegistries.SOUND_EVENT, id("block"), CLASH);
        Registry.register(BuiltInRegistries.SOUND_EVENT, id("deflect"), PARRY);
        Registry.register(BuiltInRegistries.SOUND_EVENT, id("finish"), FINISH);
        FabricDefaultAttributeRegistry.register(SOLDIER, Soldier.attributes());
        FabricDefaultAttributeRegistry.register(ARCHER, Soldier.archerAttributes());
        addToTab("combat", BLADE);
        addToTab("spawn_eggs", EGG);
        addToTab("spawn_eggs", ARCHER_EGG);
        Packets.register();
        Duels.register();
    }

    private static void addToTab(String tab, Item item) {
        CreativeModeTabEvents.modifyOutputEvent(ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                Identifier.fromNamespaceAndPath("minecraft", tab))).register(out -> out.accept(item));
    }
}
