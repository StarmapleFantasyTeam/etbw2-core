package sfmod.etbw2_core.init;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;

public class ModSounds {

    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, ShadowLoom.MODID);

    // BOSS战BGM
    public static final RegistryObject<SoundEvent> BOSS_FIGHT_MUSIC = register("music.boss_fight.final_boss");
    // 召唤仪式音效
    public static final RegistryObject<SoundEvent> RITUAL_CHARGE = register("ritual.charge");
    public static final RegistryObject<SoundEvent> RITUAL_EXPLOSION = register("ritual.explosion");
    // BOSS音效
    public static final RegistryObject<SoundEvent> TROLL_IDLE = register("entity.troll.idle");
    public static final RegistryObject<SoundEvent> TROLL_HURT = register("entity.troll.hurt");
    public static final RegistryObject<SoundEvent> TROLL_DEATH = register("entity.troll.death");
    public static final RegistryObject<SoundEvent> TROLL_STAGE_TWO = register("entity.troll.stage_two");
    public static final RegistryObject<SoundEvent> TROLL_ROTTEN_STOMP = register("entity.troll.rotten_stomp");
    public static final RegistryObject<SoundEvent> TROLL_GLOOM_CAGE = register("entity.troll.gloom_cage");
    public static final RegistryObject<SoundEvent> TROLL_DOOM_SPRINT = register("entity.troll.doom_sprint");
    public static final RegistryObject<SoundEvent> TROLL_SHADOW_SUMMON = register("entity.troll.shadow_summon");
    public static final RegistryObject<SoundEvent> TROLL_GLOOM_BEAM = register("entity.troll.gloom_beam");
    public static final RegistryObject<SoundEvent> TROLL_GROUND_SMASH = register("entity.troll.ground_smash");

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUND_EVENTS.register(name, () -> SoundEvent.createVariableRangeEvent(ShadowLoom.loc(name)));
    }
}
