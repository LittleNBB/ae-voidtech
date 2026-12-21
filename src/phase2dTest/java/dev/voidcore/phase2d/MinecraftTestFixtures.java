package dev.voidcore.phase2d;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.Difficulty;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.damagesource.DamageScaling;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.WritableLevelData;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.ticks.LevelTickAccess;
import net.neoforged.neoforge.items.ItemStackHandler;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.StructureCheck;
import dev.voidcore.structure.StructureConstruction;

/**
 * item57 行为测试共用的最小 Minecraft / 测试夹具。
 *
 * <p>只使用真实 Minecraft/NeoForge 类型，不启动 FML、不创建世界。启动步骤仅补齐
 * {@code ItemStack} 与真实 {@code ItemStackHandler.deserializeNBT} 需要的静态注册表：
 * 空的 {@code LoadingModList}/{@code ModList}、{@code SharedConstants.tryDetectVersion()}、
 * {@code Bootstrap.bootStrap()}，以及临时注册的 {@code damage_type} 注册表（只为构造
 * 真实 {@code Level} 子类以观察 {@code BlockEntity.setChanged()} 回调）。</p>
 *
 * <p>涉及 AE2 真实实现（{@code PowerCoreBlockEntity}/{@code StructureConstruction}）的用例
 * 只会在 AE2 运行时类存在时执行；标准 {@code phase2dTest} 的守卫测试要求 AE2 不在类路径上，
 * 因此这些用例在标准任务中会被 assumption 跳过，在 TEMP 专用 AE2 运行时任务中真实执行。</p>
 */
final class MinecraftTestFixtures {

    static final ResourceLocation COMPAT_CARD_ID =
            ResourceLocation.fromNamespaceAndPath("voidcore", "void_compat_card");
    static final ResourceLocation MATTER_PORT_ID =
            ResourceLocation.fromNamespaceAndPath("voidcore", "matter_conversion_port");
    static final ResourceLocation VOID_CORE_ID =
            ResourceLocation.fromNamespaceAndPath("voidcore", "void_core");
    static final ResourceLocation AE2_QUANTUM_ID =
            ResourceLocation.fromNamespaceAndPath("ae2", "quantum_entangled_singularity");
    static final ResourceLocation POWER_CORE_BE_ID =
            ResourceLocation.fromNamespaceAndPath("voidcore", "power_core");

    private static boolean bootstrapped;
    private static DimensionType dimensionType;

    private MinecraftTestFixtures() {
    }

    /** 是否能在当前类加载器中看到真实 AE2 类型（仅标准 phase2dTest 为 false）。 */
    static boolean isAe2Present() {
        try {
            Class.forName("appeng.api.stacks.AEKey", false, MinecraftTestFixtures.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError absent) {
            return false;
        }
    }

    /** 初始化真实 Minecraft 静态注册表，返回可用的 registry lookup。幂等。 */
    static synchronized HolderLookup.Provider ensureMinecraft() throws Exception {
        if (!bootstrapped) {
            Class<?> loadingModList = Class.forName("net.neoforged.fml.loading.LoadingModList");
            loadingModList.getMethod("of", List.class, List.class, List.class, List.class, Map.class)
                    .invoke(null, List.of(), List.of(), List.of(), List.of(), Map.of());

            Class<?> modListClass = Class.forName("net.neoforged.fml.ModList");
            Object modList = modListClass.getMethod("of", List.class, List.class)
                    .invoke(null, List.of(), List.of());
            Field indexedMods = modListClass.getDeclaredField("indexedMods");
            indexedMods.setAccessible(true);
            indexedMods.set(modList, Map.of());

            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
        ensureDamageTypeRegistry();
        return RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    /** 额外注册真实 AE2 运行时与 voidcore 物品/BE 类型，供真实 PowerCoreBlockEntity 行为测试使用。 */
    static synchronized HolderLookup.Provider ensureAe2Environment() throws Exception {
        HolderLookup.Provider provider = ensureMinecraft();
        ensureItem(COMPAT_CARD_ID,
                () -> new dev.voidcore.item.VoidCompatCardItem(new Item.Properties().stacksTo(1)));
        ensureItem(MATTER_PORT_ID,
                () -> new BlockItem(Blocks.STONE, new Item.Properties()));
        ensureItem(VOID_CORE_ID, () -> new Item(new Item.Properties()));
        ensureItem(AE2_QUANTUM_ID, () -> new Item(new Item.Properties().stacksTo(1)));
        ensurePowerCoreBlockEntityType();
        return provider;
    }

    private static void ensureDamageTypeRegistry() throws Exception {
        if (BuiltInRegistries.REGISTRY.get(Registries.DAMAGE_TYPE.location()) != null) {
            return;
        }
        unfreeze(BuiltInRegistries.REGISTRY);
        MappedRegistry<DamageType> registry = new MappedRegistry<>(
                Registries.DAMAGE_TYPE, Lifecycle.stable(), false);
        for (Field field : DamageTypes.class.getFields()) {
            if (field.getType() == ResourceKey.class) {
                @SuppressWarnings("unchecked")
                ResourceKey<DamageType> key = (ResourceKey<DamageType>) field.get(null);
                registry.register(key, new DamageType(key.location().getPath(),
                        DamageScaling.WHEN_CAUSED_BY_LIVING_NON_PLAYER, 0.0F), RegistrationInfo.BUILT_IN);
            }
        }
        registry.freeze();
        @SuppressWarnings({"unchecked", "rawtypes"})
        WritableRegistry root = (WritableRegistry) BuiltInRegistries.REGISTRY;
        root.register(Registries.DAMAGE_TYPE, registry, RegistrationInfo.BUILT_IN);
    }

    private static void ensureItem(ResourceLocation id, Supplier<Item> factory) throws Exception {
        if (BuiltInRegistries.ITEM.getOptional(id).isPresent()) {
            return;
        }
        unfreeze(BuiltInRegistries.ITEM);
        @SuppressWarnings({"unchecked", "rawtypes"})
        WritableRegistry raw = (WritableRegistry) BuiltInRegistries.ITEM;
        raw.register(ResourceKey.create(Registries.ITEM, id), factory.get(), RegistrationInfo.BUILT_IN);
    }

    private static void ensurePowerCoreBlockEntityType() throws Exception {
        if (BuiltInRegistries.BLOCK_ENTITY_TYPE.getOptional(POWER_CORE_BE_ID).isPresent()) {
            return;
        }
        unfreeze(BuiltInRegistries.BLOCK_ENTITY_TYPE);
        BlockEntityType<?> type = BlockEntityType.Builder
                .of((pos, state) -> null, Blocks.STONE)
                .build(null);
        @SuppressWarnings({"unchecked", "rawtypes"})
        WritableRegistry raw = (WritableRegistry) BuiltInRegistries.BLOCK_ENTITY_TYPE;
        raw.register(ResourceKey.create(Registries.BLOCK_ENTITY_TYPE, POWER_CORE_BE_ID),
                type, RegistrationInfo.BUILT_IN);
    }

    private static void unfreeze(Object registry) throws Exception {
        registry.getClass().getMethod("unfreeze").invoke(registry);
    }

    static Item item(ResourceLocation id) {
        return BuiltInRegistries.ITEM.getOptional(id)
                .orElseThrow(() -> new IllegalStateException("missing registered item " + id));
    }

    static ItemStack stack(Item item, int count) {
        return new ItemStack(item, count);
    }

    static CompoundTag savedStackTag(int slot, ItemStack stack, HolderLookup.Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Slot", slot);
        stack.save(provider, tag);
        return tag;
    }

    static CompoundTag handlerTag(int size, CompoundTag... entries) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Size", size);
        ListTag items = new ListTag();
        for (CompoundTag entry : entries) {
            items.add(entry);
        }
        tag.put("Items", items);
        return tag;
    }

    static CompoundTag rawItemTag(int slot, String id, int count) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Slot", slot);
        tag.putString("id", id);
        tag.putInt("count", count);
        return tag;
    }

    /** 用真实 handler 的 serializeNBT 产生与 BE 存档一致的子 tag。 */
    static CompoundTag serializedHandler(HolderLookup.Provider provider, ItemStack... stacks) {
        ItemStackHandler handler = new ItemStackHandler(stacks.length);
        for (int i = 0; i < stacks.length; i++) {
            handler.setStackInSlot(i, stacks[i]);
        }
        return handler.serializeNBT(provider);
    }

    static FakeLevel newFakeLevel() throws Exception {
        HolderLookup.Provider provider = ensureMinecraft();
        if (dimensionType == null) {
            dimensionType = new DimensionType(
                    OptionalLong.empty(), false, false, false, true, 1.0D,
                    true, false, -64, 384, 384,
                    TagKey.create(Registries.BLOCK,
                            ResourceLocation.withDefaultNamespace("infiniburn_overworld")),
                    ResourceLocation.withDefaultNamespace("overworld"), 0.0F,
                    new DimensionType.MonsterSettings(false, true, ConstantInt.of(0), 0));
        }
        return new FakeLevel((RegistryAccess) provider, Holder.direct(dimensionType));
    }

    /** 真实 PowerCoreBlockEntity 构造（反射避免标准 phase2dTest 编译期解析 AE2 父类）。 */
    static BlockEntity newPowerCore(FakeLevel level) throws Exception {
        Class<?> coreClass = Class.forName("dev.voidcore.blockentity.PowerCoreBlockEntity");
        Object core = coreClass.getConstructor(BlockPos.class, BlockState.class)
                .newInstance(new BlockPos(1, 2, 3), Blocks.STONE.defaultBlockState());
        BlockEntity blockEntity = (BlockEntity) core;
        blockEntity.setLevel(level);
        return blockEntity;
    }

    static Class<?> powerCoreClass() throws Exception {
        return Class.forName("dev.voidcore.blockentity.PowerCoreBlockEntity");
    }

    static void loadTag(BlockEntity core, CompoundTag tag, HolderLookup.Provider provider) throws Exception {
        powerCoreClass().getMethod("loadTag", CompoundTag.class, HolderLookup.Provider.class)
                .invoke(core, tag, provider);
    }

    static CompoundTag saveAdditional(BlockEntity core, HolderLookup.Provider provider) throws Exception {
        CompoundTag tag = new CompoundTag();
        powerCoreClass().getMethod("saveAdditional", CompoundTag.class, HolderLookup.Provider.class)
                .invoke(core, tag, provider);
        return tag;
    }

    static ItemStackHandler cardHandler(BlockEntity core) throws Exception {
        return (ItemStackHandler) powerCoreClass().getMethod("getCardHandler").invoke(core);
    }

    static ItemStackHandler quantumHandler(BlockEntity core) throws Exception {
        return (ItemStackHandler) powerCoreClass().getMethod("getQuantumSingularityHandler").invoke(core);
    }

    static net.neoforged.neoforge.items.IItemHandler inputView(BlockEntity core) throws Exception {
        return (net.neoforged.neoforge.items.IItemHandler) powerCoreClass()
                .getMethod("getInputHandler").invoke(core);
    }

    static ItemStackHandler rawInputHandler(BlockEntity core) throws Exception {
        Field field = powerCoreClass().getDeclaredField("inputHandler");
        field.setAccessible(true);
        return (ItemStackHandler) field.get(core);
    }

    static boolean hasCompatCard(BlockEntity core) throws Exception {
        return (Boolean) powerCoreClass().getMethod("hasCompatCard").invoke(core);
    }

    static Object quantumLinkState(BlockEntity core) throws Exception {
        return powerCoreClass().getMethod("getQuantumLinkState").invoke(core);
    }

    static void setQuantumLinkState(BlockEntity core, Object state) throws Exception {
        Field linkField = powerCoreClass().getDeclaredField("quantumLink");
        linkField.setAccessible(true);
        Object link = linkField.get(core);
        Field stateField = link.getClass().getDeclaredField("state");
        stateField.setAccessible(true);
        stateField.set(link, state);
    }

    static Object construction(BlockEntity core) throws Exception {
        return powerCoreClass().getMethod("getStructureConstruction").invoke(core);
    }

    static StructureConstruction.Host constructionHost() {
        return new StructureConstruction.Host() {
            @Override public BlockPos corePos() { return new BlockPos(1, 2, 3); }
            @Override public ServerLevel serverLevel() { return null; }
            @Override public int eraRank() { return 1; }
            @Override public appeng.api.storage.MEStorage onlineMeStorage() { return null; }
            @Override public StructureCheck sphereFormation() {
                return StructureCheck.of(FormationState.CHECKING);
            }
            @Override public Rotation sphereRotation() { return Rotation.NONE; }
        };
    }

    static Object craftTickets(BlockEntity core) throws Exception {
        return powerCoreClass().getMethod("craftTicketsForDiagnostics").invoke(core);
    }

    static boolean isRecoveryCompleted(Object tickets) throws Exception {
        return (Boolean) tickets.getClass().getMethod("isRecoveryCompleted").invoke(tickets);
    }

    static void markRecoveryCompleted(Object tickets) throws Exception {
        tickets.getClass().getMethod("markRecoveryCompleted").invoke(tickets);
    }

    static void installRunningJob(Object construction, int completed, int total) throws Exception {
        Class<?> jobClass = Class.forName("dev.voidcore.structure.StructureConstruction$Job");
        Class<?> targetClass = Class.forName("dev.voidcore.structure.StructureConstruction$Target");
        Class<?> blueprintClass = Class.forName("dev.voidcore.structure.StructureBlueprint");
        Class<?> progressClass = Class.forName("dev.voidcore.structure.StructureConstruction$Progress");
        Class<?> phaseClass = Class.forName("dev.voidcore.structure.StructureConstruction$Phase");

        java.lang.reflect.Constructor<?> jobCtor = jobClass.getDeclaredConstructors()[0];
        jobCtor.setAccessible(true);
        Object job = jobCtor.newInstance(
                targetClass.getField("SPHERE").get(null),
                blueprintClass.getField("CENTRAL_SPHERE").get(null),
                Rotation.NONE,
                null,
                (BooleanSupplier) () -> true,
                List.of(),
                completed,
                total);
        Field jobField = construction.getClass().getDeclaredField("job");
        jobField.setAccessible(true);
        jobField.set(construction, job);

        java.lang.reflect.Constructor<?> progressCtor = progressClass.getDeclaredConstructors()[0];
        progressCtor.setAccessible(true);
        Object running = progressCtor.newInstance(
                targetClass.getField("SPHERE").get(null),
                phaseClass.getField("RUNNING").get(null),
                completed,
                total,
                null,
                null);
        Field progressField = construction.getClass().getDeclaredField("progress");
        progressField.setAccessible(true);
        progressField.set(construction, running);
    }

    static boolean hasConstructionJob(Object construction) throws Exception {
        Field jobField = construction.getClass().getDeclaredField("job");
        jobField.setAccessible(true);
        return jobField.get(construction) != null;
    }

    static Object constructionProgress(Object construction) throws Exception {
        return construction.getClass().getMethod("progress").invoke(construction);
    }

    static Object progressComponent(Object progress, String accessor) throws Exception {
        return progress.getClass().getMethod(accessor).invoke(progress);
    }

    /** 真实 Level 子类：只记录 BlockEntity 回调相关调用，不访问区块/世界。 */
    static final class FakeLevel extends Level {
        final List<String> events = new ArrayList<>();

        FakeLevel(RegistryAccess registryAccess, Holder<DimensionType> dimension) {
            super(new Data(), Level.OVERWORLD, registryAccess, dimension,
                    () -> InactiveProfiler.INSTANCE, false, false, 0L, 0);
        }

        @Override
        public void blockEntityChanged(BlockPos pos) {
            events.add("blockEntityChanged:" + pos);
        }

        @Override
        public void invalidateCapabilities(BlockPos pos) {
            events.add("invalidateCapabilities:" + pos);
        }

        @Override
        public void updateNeighbourForOutputSignal(BlockPos pos, Block block) {
            events.add("updateNeighbourForOutputSignal:" + pos);
        }

        @Override
        public void sendBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, int flags) {
            events.add("sendBlockUpdated:" + pos);
        }

        @Override
        public boolean hasChunkAt(BlockPos pos) {
            return true;
        }

        @Override
        public boolean hasChunkAt(int x, int z) {
            return true;
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return Blocks.STONE.defaultBlockState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public void playSeededSound(Player player, double x, double y, double z,
                                    Holder<SoundEvent> sound, SoundSource source, float volume, float pitch, long seed) {
        }

        @Override
        public void playSeededSound(Player player, Entity entity, Holder<SoundEvent> sound,
                                    SoundSource source, float volume, float pitch, long seed) {
        }

        @Override
        public String gatherChunkSourceStats() {
            return "";
        }

        @Override
        public Entity getEntity(int id) {
            return null;
        }

        @Override
        public TickRateManager tickRateManager() {
            return null;
        }

        @Override
        public MapItemSavedData getMapData(MapId id) {
            return null;
        }

        @Override
        public void setMapData(MapId id, MapItemSavedData data) {
        }

        @Override
        public MapId getFreeMapId() {
            return null;
        }

        @Override
        public void destroyBlockProgress(int id, BlockPos pos, int progress) {
        }

        @Override
        public Scoreboard getScoreboard() {
            return null;
        }

        @Override
        public RecipeManager getRecipeManager() {
            return null;
        }

        @Override
        protected LevelEntityGetter<Entity> getEntities() {
            return null;
        }

        @Override
        public PotionBrewing potionBrewing() {
            return null;
        }

        @Override
        public void setDayTimeFraction(float fraction) {
        }

        @Override
        public float getDayTimeFraction() {
            return 0.0F;
        }

        @Override
        public float getDayTimePerTick() {
            return 0.0F;
        }

        @Override
        public void setDayTimePerTick(float fraction) {
        }

        @Override
        public ChunkSource getChunkSource() {
            return null;
        }

        @Override
        public LevelTickAccess<Block> getBlockTicks() {
            return null;
        }

        @Override
        public LevelTickAccess<Fluid> getFluidTicks() {
            return null;
        }

        @Override
        public void gameEvent(Holder<GameEvent> event, Vec3 pos, GameEvent.Context context) {
        }

        @Override
        public void levelEvent(Player player, int type, BlockPos pos, int data) {
        }

        @Override
        public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) {
            return null;
        }

        @Override
        public FeatureFlagSet enabledFeatures() {
            return FeatureFlags.DEFAULT_FLAGS;
        }

        @Override
        public float getShade(Direction direction, boolean shade) {
            return 0.0F;
        }

        @Override
        public List<? extends Player> players() {
            return List.of();
        }
    }

    private static final class Data implements WritableLevelData {
        private final GameRules rules = new GameRules();

        @Override
        public BlockPos getSpawnPos() {
            return BlockPos.ZERO;
        }

        @Override
        public float getSpawnAngle() {
            return 0.0F;
        }

        @Override
        public long getGameTime() {
            return 0L;
        }

        @Override
        public long getDayTime() {
            return 0L;
        }

        @Override
        public boolean isThundering() {
            return false;
        }

        @Override
        public boolean isRaining() {
            return false;
        }

        @Override
        public void setRaining(boolean raining) {
        }

        @Override
        public boolean isHardcore() {
            return false;
        }

        @Override
        public GameRules getGameRules() {
            return rules;
        }

        @Override
        public Difficulty getDifficulty() {
            return Difficulty.NORMAL;
        }

        @Override
        public boolean isDifficultyLocked() {
            return false;
        }

        @Override
        public void setSpawn(BlockPos pos, float angle) {
        }
    }
}
