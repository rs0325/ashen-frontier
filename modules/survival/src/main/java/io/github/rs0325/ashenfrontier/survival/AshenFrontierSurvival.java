package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.climate.ClimateQuery;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.time.GameTime;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProfile;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipmentChangedEvent;
import io.github.rs0325.ashenfrontier.core.food.CultivationQuery;
import io.github.rs0325.ashenfrontier.core.food.CultivationRules;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodStorage;
import io.github.rs0325.ashenfrontier.core.food.IntakeRules;
import io.github.rs0325.ashenfrontier.core.medical.InfectionContactEvent;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingCompletedEvent;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.core.terminal.TerminalAttachments;
import io.github.rs0325.ashenfrontier.core.terminal.TerminalModulesUpdate;
import io.github.rs0325.ashenfrontier.world.BlockContamination;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.MudBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;

@Mod(AshenFrontierSurvival.MOD_ID)
public final class AshenFrontierSurvival {
    public static final String MOD_ID="ashen_frontier_survival";
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS=DeferredRegister.create(net.neoforged.neoforge.registries.NeoForgeRegistries.ATTACHMENT_TYPES,MOD_ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<AttachmentType<PhysiologyData>> DATA=ATTACHMENTS.register("physiology",
            ()->AttachmentType.builder(PhysiologyData::new).serialize(new PhysiologyAttachment()).build());
    static final Supplier<AttachmentType<IntakeLedger>> INTAKE=ATTACHMENTS.register("intake_receipts",
            ()->AttachmentType.builder(IntakeLedger::new).serialize(new IntakeLedger.Serializer()).copyOnDeath().build());
    public static final Supplier<EntityType<BelongingsEntity>> BELONGINGS=ENTITIES.register("belongings",
            ()->EntityType.Builder.of(BelongingsEntity::new,MobCategory.MISC)
                    .sized(0.7F,0.7F).fireImmune().clientTrackingRange(8).updateInterval(20).build("belongings"));
    static final ModConfigSpec SPEC;
    static final ModConfigSpec.BooleanValue EFFECTS;
    static {
        var builder=new ModConfigSpec.Builder();
        EFFECTS=builder.comment("falseは生理効果無効。計算と保存は継続し、無効中の損傷を後払いしない。").define("physiologyEffects",true);
        SPEC=builder.build();
    }
    static final IdentityHashMap<ServerPlayer,SurvivalRuntime> ACTIVE=new IdentityHashMap<>();
    static final IdentityHashMap<ServerPlayer,UUID> CREATED_BELONGINGS=new IdentityHashMap<>();
    private static final TreeMap<Long,LinkedHashSet<SurvivalRuntime>> DUE=new TreeMap<>();
    static boolean APPLYING_DAMAGE;

    public AshenFrontierSurvival(IEventBus bus,ModContainer container) {
        Nuclides.install();ExposureSources.install();
        ATTACHMENTS.register(bus);ENTITIES.register(bus);container.registerConfig(ModConfig.Type.SERVER,SPEC);
        bus.addListener(PhysiologyUpdate::register);
        NeoForge.EVENT_BUS.addListener(IntakeService::use);
        NeoForge.EVENT_BUS.addListener(MedicalService::use);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::infectionContact);
        NeoForge.EVENT_BUS.addListener(FoodStorageService::observe);
        NeoForge.EVENT_BUS.addListener(FoodStorageService::history);
        NeoForge.EVENT_BUS.addListener(FoodStorageService::player);
        NeoForge.EVENT_BUS.addListener(FoodStorageService::join);
        NeoForge.EVENT_BUS.addListener(FoodStorageService::leave);
        NeoForge.EVENT_BUS.addListener(FoodStorageService::pickup);
        NeoForge.EVENT_BUS.addListener(FoodStorageService::tick);
        NeoForge.EVENT_BUS.addListener((CultivationQuery event)->{
            if(event.waterOrigin!=null&&event.waterOrigin.state()==FoodOrigin.State.INVALIDATED) {
                event.provide(IntakeRules.denied("origin_invalidated"));return;
            }
            if(event.waterOrigin!=null&&event.waterOrigin.profile().equals("ashen_frontier:concentrated_residue")) {
                event.provide(IntakeRules.denied("water_quality"));return;
            }
            if(event.origin==null||event.stages==null) return;
            if(event.waterOrigin==null)return;
            var waterCheck=CultivationRules.waterOrigin(event.origin.mapVersion(),event.origin.manifest(),event.water,
                    event.waterOrigin.mapVersion(),event.waterOrigin.manifest(),event.waterOrigin.profile(),event.waterOrigin.state().name());
            if(!waterCheck.accepted()){event.provide(waterCheck);return;}
            event.provide(CultivationRules.check(event.origin.profile(),event.origin.state().name(),
                    event.species,event.substrate,event.water,event.stages.equals(SoilContamination.Stages.CLEAN),
                    event.waterOrigin!=null&&event.waterOrigin.state()==FoodOrigin.State.CONFIRMED));
        });
        NeoForge.EVENT_BUS.addListener((io.github.rs0325.ashenfrontier.core.ToolWearEvent event)->{
            if(EFFECTS.get()&&event.user() instanceof ServerPlayer player) {
                var runtime=ACTIVE.get(player);if(runtime==null)return;
                var body=runtime.data.body;double extra=body.wearFraction+event.base()*(body.wearFactor()-1);
                double whole=Math.floor(extra+1e-12);body.wearFraction=Math.max(0,extra-whole);event.add(whole);
            }
        });
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::login);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::logout);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,AshenFrontierSurvival::playerDeath);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::deathDrops);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.Clone event)->{
            if(event.getOriginal() instanceof ServerPlayer original) {
                CREATED_BELONGINGS.remove(original);
                IntakeService.clear(original);
                MedicalService.clear(original);
                var previous=ACTIVE.remove(original);if(previous!=null)previous.logout();
                var sourceData=original.getData(DATA);
                PhysiologyData copied;
                if(sourceData.blocked()) {
                    copied=PhysiologyData.failed(sourceData.failure);
                } else {
                    var serializer=new PhysiologyAttachment();
                    copied=serializer.read(event.getEntity(),serializer.write(sourceData,original.registryAccess()),original.registryAccess());
                    if(event.isWasDeath())copied.prepareFainting();
                }
                event.getEntity().setData(DATA,copied);
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent event)->{
            login(new PlayerEvent.PlayerLoggedInEvent(event.getEntity()));
            if(event.getEntity() instanceof ServerPlayer player&&player.connection.hasChannel(TerminalModulesUpdate.TYPE)) {
                PacketDistributor.sendToPlayer(player,new TerminalModulesUpdate(List.copyOf(player.getData(TerminalAttachments.MODULES))));
            }
        });
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGH,AshenFrontierSurvival::tick);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::playerTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW,AshenFrontierSurvival::damage);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::preDamage);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::equipmentChanged);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::handEquipmentChanged);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::processingCompleted);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::jump);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::sleep);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::continueSleep);
        NeoForge.EVENT_BUS.addListener(AshenFrontierSurvival::breakSpeed);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event)->{ACTIVE.clear();CREATED_BELONGINGS.clear();DUE.clear();SurvivalRuntime.INPUTS.clear();IntakeService.clear();MedicalService.clear();FoodStorageService.clear();ExposureSources.clear();});
    }
    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID,path); }

    static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if(event.getEntity() instanceof ServerPlayer player) {
            var previous=ACTIVE.remove(player);if(previous!=null)unschedule(previous);
            if(player.getData(DATA).blocked()) {
                PhysiologyUpdate.send(player,new PhysiologyUpdate(0,true,EFFECTS.get(),false,true,0,1,0,0));return;
            }
            var runtime=new SurvivalRuntime(player);ACTIVE.put(player,runtime);runtime.login();
        }
    }
    static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer player) {
            CREATED_BELONGINGS.remove(player);
            IntakeService.clear(player);
            MedicalService.clear(player);
            FoodStorageService.detach(player);
            var runtime=ACTIVE.remove(player);if(runtime!=null)runtime.logout();
        }
    }
    private static void playerDeath(LivingDeathEvent event) {
        if(!event.isCanceled()&&event.getEntity() instanceof ServerPlayer player) {
            IntakeService.clear(player);
            MedicalService.clear(player);
            var runtime=ACTIVE.remove(player);if(runtime!=null)runtime.logout();
        }
    }
    private static Vec3 safeBelongingsPos(ServerLevel level,Vec3 deathPos) {
        int minY=level.getMinBuildHeight()+1;
        int maxY=level.getMaxBuildHeight()-1;
        double clampedY=Math.clamp(deathPos.y,minY,maxY);
        var base=BlockPos.containing(deathPos.x,clampedY,deathPos.z);
        if(isOpenBelongingsSpace(level,base))return new Vec3(deathPos.x,clampedY,deathPos.z);
        for(int dy=1;dy<=16;dy++) {
            var candidate=base.above(dy);
            if(candidate.getY()<=maxY&&isOpenBelongingsSpace(level,candidate))return Vec3.atBottomCenterOf(candidate);
        }
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++) {
            if(dx==0&&dz==0)continue;
            var candidate=base.offset(dx,0,dz);
            if(isOpenBelongingsSpace(level,candidate))return Vec3.atBottomCenterOf(candidate);
        }
        return new Vec3(deathPos.x,clampedY,deathPos.z);
    }
    private static boolean isOpenBelongingsSpace(ServerLevel level,BlockPos pos) {
        var state=level.getBlockState(pos);
        return state.getCollisionShape(level,pos).isEmpty()&&!state.getFluidState().is(FluidTags.LAVA);
    }
    private static void deathDrops(LivingDropsEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player))return;
        if(CREATED_BELONGINGS.containsKey(player)) {
            event.getDrops().clear();event.setCanceled(true);return;
        }
        var stacks=new ArrayList<ItemStack>();
        for(var drop:event.getDrops()) {
            var stack=drop.getItem();
            if(!stack.isEmpty())stacks.add(stack.copy());
        }
        if(stacks.isEmpty())return;
        var level=player.serverLevel();
        var server=level.getServer();
        FoodStorageService.remember(player);
        FoodStorageData.get(level).capture(player.getUUID(),level,player.blockPosition());
        var belongings=BELONGINGS.get().create(level);
        if(belongings==null)return;
        UUID id=UUID.randomUUID();
        String teamId=TeamData.get(server).teamFor(player.getUUID()).map(TeamData.Team::id).orElse("");
        long now=level.getGameTime();
        var pos=safeBelongingsPos(level,player.position());
        belongings.setPos(pos.x,pos.y,pos.z);
        belongings.initialize(id,player.getUUID(),player.getGameProfile().getName(),teamId,now,stacks);
        if(level.addFreshEntity(belongings)) {
            CREATED_BELONGINGS.put(player,id);
            BelongingsLedger.get(server).register(id,player.getUUID(),teamId,
                    level.dimension().location().toString(),belongings.blockPosition(),now,belongings.totalItemCount());
            FoodStorageService.remember(belongings);
            for(var stack:belongings.storedItems()) {
                if(stack.has(FoodProperties.EVIDENCE)) {
                    FoodStorage.observe(level,belongings.getUUID(),belongings.blockPosition(),stack);
                }
            }
            event.getDrops().clear();
            event.setCanceled(true);
            player.sendSystemMessage(Component.translatable("survival.ashen_frontier.belongings.created",
                    belongings.blockPosition().toShortString()));
        }
    }
    static void unschedule(SurvivalRuntime runtime) {
        var set=DUE.get(runtime.scheduled);
        if(set!=null) { set.remove(runtime);if(set.isEmpty())DUE.remove(runtime.scheduled); }
        runtime.scheduled=-1;
    }
    static void schedule(SurvivalRuntime runtime,int ticks) {
        unschedule(runtime);runtime.scheduled=(long)runtime.player.server.getTickCount()+ticks;
        DUE.computeIfAbsent(runtime.scheduled,k->new LinkedHashSet<>()).add(runtime);
    }
    private static void tick(ServerTickEvent.Pre event) {
        long tick=event.getServer().getTickCount(),deadline=System.nanoTime()+100_000;
        while(!DUE.isEmpty()&&DUE.firstKey()<=tick&&System.nanoTime()<deadline) {
            var first=DUE.firstEntry();var runtime=first.getValue().getFirst();unschedule(runtime);
            var level=runtime.player.serverLevel();long start=System.nanoTime();
            long allowance=Math.min(deadline-start,EnvironmentBudget.remaining(level));
            if(allowance>0)runtime.work(start+allowance,8);
            EnvironmentBudget.charge(level,System.nanoTime()-start);
            if(runtime.scheduled<0&&runtime.data.online)runtime.schedule(1);
        }
    }
    private static void playerTick(PlayerTickEvent.Post event) {
        if(event.getEntity() instanceof ServerPlayer player) {
            var runtime=ACTIVE.get(player);
            if(runtime!=null) {
                if(EFFECTS.get()&&runtime.data.body.exhausted)player.setSprinting(false);
                runtime.postTick();
            }
        }
    }
    private static final ResourceLocation KNAPPING_SURFACE = AshenFrontierCore.id("knapping_surface");

    private static void equipmentChanged(LivingEquipmentChangeEvent event) {
        if(event.getEntity() instanceof ServerPlayer player&&event.getSlot().isArmor()) {
            var runtime=ACTIVE.get(player);if(runtime==null)return;
            var mapped=switch(event.getSlot()) {
                case HEAD -> EquipmentProfile.Slot.HEAD;
                case CHEST -> EquipmentProfile.Slot.CHEST;
                case LEGS -> EquipmentProfile.Slot.LEGS;
                case FEET -> EquipmentProfile.Slot.FEET;
                default -> null;
            };
            if(mapped!=null)runtime.onEquipmentSlotChanged(mapped,event.getFrom(),event.getTo());
        }
    }
    private static void handEquipmentChanged(HandEquipmentChangedEvent event) {
        var runtime=ACTIVE.get(event.player());
        if(runtime!=null)runtime.onEquipmentSlotChanged(EquipmentProfile.Slot.HANDS,event.previous(),event.current());
    }
    private static void processingCompleted(ProcessingCompletedEvent event) {
        var runtime=ACTIVE.get(event.player());
        if(runtime==null||event.player().isCreative()||event.player().isSpectator())return;
        if(KNAPPING_SURFACE.equals(event.facility())||event.toolWear()>0) {
            runtime.wearGloves();
        }
    }
    private static boolean isCutDamage(DamageSource source) {
        if(isNonWoundDamage(source))return false;
        if(source.is(DamageTypes.GENERIC)||source.is(DamageTypes.FLY_INTO_WALL)||source.is(DamageTypes.WITHER_SKULL))return false;
        return !source.is(DamageTypeTags.BYPASSES_ARMOR)&&!source.is(DamageTypeTags.IS_FIRE)
                &&!source.is(DamageTypeTags.IS_EXPLOSION)&&!source.is(DamageTypeTags.IS_DROWNING)
                &&!source.is(DamageTypeTags.IS_FREEZING)&&!source.is(DamageTypeTags.IS_LIGHTNING)
                &&!source.is(DamageTypeTags.IS_FALL)&&!source.is(DamageTypeTags.WITCH_RESISTANT_TO);
    }
    private static double combineBarrier(double explicitBarrier,double equipmentBarrier) {
        return Math.clamp(1.0-(1.0-explicitBarrier)*(1.0-equipmentBarrier),0.0,1.0);
    }
    private static void damage(LivingDamageEvent.Post event) {
        if(!APPLYING_DAMAGE&&event.getEntity() instanceof ServerPlayer player) {
            var runtime=ACTIVE.get(player);
            double hp=event.getNewDamage();
            double rawHp=event.getOriginalDamage();
            if(runtime==null||rawHp<=0)return;
            var source=event.getSource();
            var protection=runtime.protection();
            if(hp>0) {
                boolean drown=source.is(DamageTypes.DROWN);
                boolean nonWound=isNonWoundDamage(source);
                double entericProb=(drown||isInAnyWater(player))&&isInPollutedWater(player)?Infection.P0_ENTERIC_DROWNING:0;
                double woundProb=0;
                if(!nonWound&&hp>=2.0) {
                    woundProb=isContaminatedWoundEnvironment(player)?Infection.P0_WOUND_CONTAMINATED:Infection.P0_WOUND_TRAUMA;
                }
                runtime.hit(hp,woundProb,entericProb,protection.woundBarrier());
            }
            if(source.is(DamageTypeTags.IS_FALL)) {
                if(protection.fallReduction()>0&&protection.fallMaxReductionHp()>0)runtime.wearOnFall();
            } else if(isCutDamage(source)&&protection.cutReduction()>0) {
                runtime.wearOnCutHit(rawHp);
            }
        }
    }
    private static boolean isNonWoundDamage(DamageSource source) {
        return source.is(DamageTypes.DROWN)||source.is(DamageTypes.IN_WALL)||source.is(DamageTypes.STARVE)
                ||source.is(DamageTypes.ON_FIRE)||source.is(DamageTypes.IN_FIRE)||source.is(DamageTypes.FREEZE)
                ||source.is(DamageTypes.GENERIC_KILL)||source.is(DamageTypes.MAGIC)||source.is(DamageTypes.INDIRECT_MAGIC)
                ||source.is(DamageTypes.WITHER)||source.is(DamageTypes.FELL_OUT_OF_WORLD)||source.is(DamageTypes.OUTSIDE_BORDER)
                ||source.is(DamageTypes.BAD_RESPAWN_POINT)||source.is(DamageTypes.DRY_OUT)||source.is(DamageTypes.CRAMMING)
                ||source.is(DamageTypes.DRAGON_BREATH)||source.is(DamageTypes.SONIC_BOOM);
    }
    private static void infectionContact(InfectionContactEvent event) {
        var runtime=ACTIVE.get(event.player());
        if(runtime==null||runtime.data.blocked())return;
        var protection=runtime.protection();
        switch(event.cause()) {
            case ENTERIC_DROWNING -> runtime.infectionContact(Infection.Type.ENTERIC,Infection.P0_ENTERIC_DROWNING,event.barrierReduction());
            case ENTERIC_CONTAMINATED_INTAKE -> runtime.infectionContact(Infection.Type.ENTERIC,Infection.P0_ENTERIC_CONTAMINATED_INTAKE,event.barrierReduction());
            case WOUND_TRAUMA -> runtime.infectionContact(Infection.Type.WOUND,Infection.P0_WOUND_TRAUMA,combineBarrier(event.barrierReduction(),protection.woundBarrier()));
            case WOUND_CONTAMINATED -> runtime.infectionContact(Infection.Type.WOUND,Infection.P0_WOUND_CONTAMINATED,combineBarrier(event.barrierReduction(),protection.woundBarrier()));
            case ZOONOTIC_BITE -> runtime.infectionContact(Infection.Type.ZOONOTIC,Infection.P0_ZOONOTIC_BITE,combineBarrier(event.barrierReduction(),protection.biteReduction()));
            case ZOONOTIC_MEAT_BARE_HAND -> {
                runtime.infectionContact(Infection.Type.ZOONOTIC,Infection.P0_ZOONOTIC_MEAT_BARE_HAND,combineBarrier(event.barrierReduction(),protection.handContactReduction()));
                if(protection.handContactReduction()>0)runtime.wearGloves();
            }
            case ZOONOTIC_MEAT_TOOL -> {
                runtime.infectionContact(Infection.Type.ZOONOTIC,Infection.P0_ZOONOTIC_MEAT_TOOL,combineBarrier(event.barrierReduction(),protection.handContactReduction()));
                if(protection.handContactReduction()>0)runtime.wearGloves();
            }
        }
        event.markHandled();
    }
    private static boolean isInAnyWater(ServerPlayer player) {
        if(player.isInWater())return true;
        var level=player.serverLevel();
        return isWaterFluid(level.getFluidState(player.blockPosition()))
                ||isWaterFluid(level.getFluidState(BlockPos.containing(player.getEyePosition())));
    }
    private static boolean isWaterFluid(FluidState fluid) {
        if(fluid.isEmpty())return false;
        if(fluid.is(FluidTags.WATER))return true;
        var key=BuiltInRegistries.FLUID.getKey(fluid.getType());
        if(!key.getNamespace().equals("ashen_frontier"))return false;
        String path=key.getPath();
        return path.contains("clean_water")||path.contains("pure_water")||path.contains("ultrapure_water")
                ||path.contains("raw_water")||path.contains("turbid_water")||path.contains("contaminated_water")
                ||path.contains("toxic_water")||path.contains("polluted_seawater");
    }
    private static boolean isInPollutedWater(ServerPlayer player) {
        var level=player.serverLevel();
        return isPollutedFluid(level.getFluidState(player.blockPosition()))
                ||isPollutedFluid(level.getFluidState(BlockPos.containing(player.getEyePosition())));
    }
    private static boolean isPollutedFluid(FluidState fluid) {
        if(fluid.isEmpty())return false;
        var key=BuiltInRegistries.FLUID.getKey(fluid.getType());
        String path=key.getPath();
        if(key.getNamespace().equals("ashen_frontier")&&(path.endsWith("clean_water")||path.endsWith("pure_water")||path.endsWith("ultrapure_water")))return false;
        return fluid.is(FluidTags.WATER)||(key.getNamespace().equals("ashen_frontier")
                &&(path.contains("raw_water")||path.contains("turbid_water")||path.contains("contaminated_water")||path.contains("toxic_water")||path.contains("polluted_seawater")));
    }
    private static boolean isContaminatedWoundEnvironment(ServerPlayer player) {
        if(isInAnyWater(player))return true;
        var level=player.serverLevel();
        if(!level.canSeeSky(player.blockPosition()))return false;
        var ground=player.getOnPos();
        var state=level.getBlockState(ground);
        if(state.getBlock() instanceof MudBlock||state.is(Blocks.MUDDY_MANGROVE_ROOTS))return true;
        var soil=BlockContamination.get(level,ground);
        return soil.isPresent()&&soil.get().stage(SoilContamination.Kind.BIOLOGICAL)>=1;
    }
    private static void preDamage(LivingDamageEvent.Pre event) {
        if(!(event.getEntity() instanceof ServerPlayer player))return;
        var runtime=ACTIVE.get(player);
        if(runtime==null)return;
        var source=event.getSource();
        if(source.is(DamageTypes.STARVE)) { event.setNewDamage(0);return; }
        if(APPLYING_DAMAGE)return;
        double raw=event.getNewDamage();
        if(raw<=0)return;
        var protection=runtime.protection();
        if(source.is(DamageTypeTags.IS_FALL)) {
            if(protection.fallReduction()>0&&protection.fallMaxReductionHp()>0) {
                event.setNewDamage((float)protection.applyFallReduction(raw));
            }
        } else if(isCutDamage(source)&&protection.cutReduction()>0) {
            event.setNewDamage((float)protection.applyCutReduction(raw));
        }
    }
    private static void jump(LivingEvent.LivingJumpEvent event) {
        if(event.getEntity() instanceof ServerPlayer player) {
            var runtime=ACTIVE.get(player);
            if(runtime!=null) {
                if(EFFECTS.get()&&runtime.data.body.exhausted) {
                    var motion=player.getDeltaMovement();player.setDeltaMovement(motion.x,Math.min(0,motion.y),motion.z);
                } else runtime.jump();
            }
        }
    }
    private static void sleep(CanPlayerSleepEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player))return;
        var runtime=ACTIVE.get(player);if(runtime!=null)runtime.capture();
        if(runtime==null||!runtime.sleepReady()) { event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);return; }
        if(!player.level().getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)&&event.getProblem()==Player.BedSleepingProblem.NOT_POSSIBLE_NOW)
            event.setProblem(unsafeAt(player,event.getPos())?Player.BedSleepingProblem.NOT_SAFE:null);
    }
    private static boolean unsafeAt(ServerPlayer player,net.minecraft.core.BlockPos bed) {
        if(player.isCreative())return false;
        var center=net.minecraft.world.phys.Vec3.atBottomCenterOf(bed);
        return !player.level().getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class,
                new net.minecraft.world.phys.AABB(center.add(-8,-5,-8),center.add(8,5,8)),
                monster->monster.isPreventingPlayerRest(player)).isEmpty();
    }
    private static void continueSleep(CanContinueSleepingEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player))return;
        var runtime=ACTIVE.get(player);
        if(runtime==null||!runtime.sleepReady())event.setContinueSleeping(false);
        else if(!player.level().getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)&&event.getProblem()==Player.BedSleepingProblem.NOT_POSSIBLE_NOW)
            event.setContinueSleeping(true);
    }
    private static void breakSpeed(PlayerEvent.BreakSpeed event) {
        if(!(event.getEntity() instanceof ServerPlayer player))return;
        var runtime=ACTIVE.get(player);
        if(runtime!=null) {
            runtime.heavy();
            if(EFFECTS.get())event.setNewSpeed((float)(event.getNewSpeed()*runtime.workFactor()));
        }
    }
    /** 採掘除去フックが使う粉じん対象。段階値を連続濃度へ変換しない。 */
    public static boolean miningTarget(net.minecraft.server.level.ServerLevel level,net.minecraft.core.BlockPos pos,
                                       net.minecraft.world.level.block.state.BlockState state) {
        return io.github.rs0325.ashenfrontier.world.BlockContamination.isTarget(state)||RadiationField.mineral(level,pos,state);
    }
    /** サーバーの除去成功後にだけ呼ぶ。soilは除去前の連続値、鉱物で値がなければnull。 */
    public static void mined(ServerPlayer player,SoilContamination soil) {
        blockMined(player,true,soil);
    }
    /** サーバーのブロック除去成功後に呼ぶ。発じん対象は粉じんパルス・マスク摩耗も進める。 */
    public static void blockMined(ServerPlayer player,boolean dustyTarget,SoilContamination soil) {
        var runtime=ACTIVE.get(player);if(runtime==null)return;
        if(dustyTarget)runtime.mining(soil);
        if(!player.isCreative()&&!player.isSpectator()) {
            runtime.wearGloves();
            if(dustyTarget)runtime.wearDustMask();
        }
    }

    /** ワールド開始からの経過GAME秒を日長履歴から算出する。climate未接続時は既定日長で換算する。 */
    public static double elapsedGameSeconds(ServerLevel level) {
        long now = level.getGameTime();
        var override = SurvivalRuntime.INPUTS.get(level);
        if (override == null) {
            var climateSeconds = ClimateQuery.elapsedGameSeconds(level, now);
            if (climateSeconds.isPresent()) return climateSeconds.getAsDouble();
            return GameTime.gameSeconds(now);
        }
        var history = override.clock(level);
        if (history.isEmpty()) return GameTime.gameSeconds(now);
        var h = history.get();
        var first = h.changes().getFirst();
        if (now <= first.tick()) {
            return GameTime.gameSeconds(now, first.ticksPerDay());
        }
        double beforeFirst = first.tick() > 0 ? GameTime.gameSeconds(first.tick(), first.ticksPerDay()) : 0.0;
        return beforeFirst + GameTime.gameSeconds(first.tick(), now, h);
    }

    /** 露天でない屋根下・屋内ならtrue（読み取り専用でRoomAirへ副作用を起こさない）。 */
    public static boolean isIndoor(ServerLevel level, BlockPos pos) {
        if (!level.canSeeSky(pos)) return true;
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) > pos.getY();
    }

}
