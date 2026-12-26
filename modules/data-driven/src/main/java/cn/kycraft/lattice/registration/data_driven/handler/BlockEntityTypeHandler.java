package cn.kycraft.lattice.registration.data_driven.handler;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.json.DataJson;
import java.util.Objects;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.data_driven.TypeHandler;
import cn.kycraft.lattice.registration.data_driven.context.BuildContext;
import cn.kycraft.lattice.registration.data_driven.context.RegBuildContext;
import cn.kycraft.lattice.registration.data_driven.dedup.EffectiveId;
import cn.kycraft.lattice.registration.data_driven.pipeline.DefinitionKey;
import cn.kycraft.lattice.registration.data_driven.pipeline.HandlerCapability;
import cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaim;
import cn.kycraft.lattice.registration.data_driven.validation.ValidationContext;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import org.slf4j.Logger;

import java.util.List;
import java.util.Set;

/**
 * Built-in handler for embedded {@code block_entity} definitions inside block entries.
 *
 * <p>The handler validates block ownership, wires valid block suppliers and registers the
 * resulting block-entity type through {@code FactoryRegistry}. It participates in strict
 * preflight and registry-claim reporting.</p>
 */
public class BlockEntityTypeHandler implements TypeHandler<BlockEntityDef> {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Creates the built-in embedded block-entity handler. */
    public BlockEntityTypeHandler() {}

    /**
     * Returns the pipeline key for block-entity definitions.
     * @return {@code block_entities}
     */
    @Override
    public String getTypeName() { return "block_entities"; }

    /**
     * Returns the phase used for definitions embedded in other registry entries.
     * @return {@link TypeHandler#PHASE_EMBEDDED}
     */
    @Override
    public int getPhase() { return PHASE_EMBEDDED; }

    /**
     * Reports the strict-pipeline hooks supported by this handler.
     * @return immutable set containing strict preflight and registry-claim reporting
     */
    @Override
    public Set<HandlerCapability> capabilities() {
        return Set.of(
                HandlerCapability.STRICT_PREFLIGHT,
                HandlerCapability.REGISTRY_CLAIMS
        );
    }

    /**
     * Reports that the handler validates parent definitions and factories during strict preflight.
     * @return {@code true}
     */
    @Override
    public boolean strictValidationImplemented() {
        return true;
    }

    /**
     * Returns the parent definition type to scan for embedded entries.
     * @return {@code blocks}
     */
    @Override
    public String getParentTypeName() { return "blocks"; }

    /**
     * Returns the field that holds the embedded block-entity definition.
     * @return {@code block_entity}
     */
    @Override
    public String getEmbeddedKeyName() { return "block_entity"; }

    /**
     * Copies the embedded object, annotates it with the host block ID, and transfers a primitive
     * host {@code state_machine} value to {@code params.state_machine} on the copy.
     * @param blockJson host block definition
     * @return a singleton list containing the copied definition, or {@code null} when absent
     * @throws NullPointerException if an embedded entry has no host ID
     */
    @Override
    public List<JsonObject> extractEmbedded(JsonObject blockJson) {
        EmbeddedInput input = DataJson.GSON.fromJson(blockJson, EmbeddedInput.class);
        if (input.blockEntity == null) return null;
        JsonObject be = input.blockEntity.deepCopy();
        be.addProperty("_parent_block", Objects.requireNonNull(input.id, "id"));
        if (input.stateMachine != null && input.stateMachine.isJsonPrimitive()) {
            ParamsInput definition = DataJson.GSON.fromJson(be, ParamsInput.class);
            JsonObject params = definition.params == null ? new JsonObject() : definition.params;
            params.addProperty("state_machine", DataJson.GSON.fromJson(input.stateMachine, String.class));
            be.add("params", params);
        }
        return List.of(be);
    }

    /**
     * Decodes the factory name, host identity, and parameters from the embedded definition.
     * @param json embedded object after extraction
     * @return parsed definition
     * @throws NullPointerException if the factory name or host identity is absent
     */
    @Override
    public BlockEntityDef parse(JsonObject json) {
        BlockEntityDef definition = DataJson.GSON.fromJson(json, BlockEntityDef.class);
        Objects.requireNonNull(definition.beType(), "beType");
        Objects.requireNonNull(definition.parentBlockId(), "parentBlockId");
        return definition;
    }

    /**
     * A block entity has no id of its own in JSON: the loader keys it by the host block's id, so two
     * block-entity entries sharing a parent block are duplicates. The parent id is normalized with
     * {@link EffectiveId} so an explicit {@code minecraft:} prefix collides with a bare id, exactly as
     * it does for the parent block itself.
     *
     * @param modId      the owning mod's id, used for parent ids without their own namespace
     * @param definition the parsed block-entity definition
     * @return the effective id of the host block
     */
    @Override
    public String resolveIdentity(String modId, BlockEntityDef definition) {
        return EffectiveId.ofLegacy(modId, definition.parentBlockId());
    }

    /**
     * Keys the entry by its host block. Strict mode preserves explicitly qualified IDs;
     * legacy mode maps an explicit {@code minecraft} namespace to the owning mod.
     * @param modId owning mod's namespace for implicit IDs
     * @param definition parsed embedded definition
     * @param strict whether to use strict identity normalization
     * @return normalized host block ID
     */
    @Override
    public String resolveIdentity(String modId, BlockEntityDef definition, boolean strict) {
        return strict
                ? EffectiveId.of(modId, definition.parentBlockId())
                : resolveIdentity(modId, definition);
    }

    /**
     * Records strict preflight diagnostics for an invalid qualified host ID, a missing host block
     * definition, or an unavailable block-entity factory.
     * @param definition parsed definition to validate
     * @param context diagnostic sink and lookup context
     */
    @Override
    public void validate(BlockEntityDef definition, ValidationContext context) {
        String parent = definition.parentBlockId();
        if (parent.indexOf(':') <= 0 || ResourceLocation.tryParse(parent) == null) {
            context.error(
                    cn.kycraft.lattice.registration.data_driven.pipeline.BuildDiagnostic.Code.INVALID_IDENTITY,
                    "/id",
                    "Parent block id '" + parent + "' must be an explicit namespace-qualified resource location",
                    "Write the parent block id as '<namespace>:<path>'."
            );
        }
        context.requireDefinition(
                new DefinitionKey("blocks", EffectiveId.of(context.hostModId(), parent)),
                ""
        );
        if (!context.factoryAvailable(ValidationContext.FactoryType.BLOCK_ENTITY, definition.beType())) {
            context.error(
                    cn.kycraft.lattice.registration.data_driven.pipeline.BuildDiagnostic.Code.UNKNOWN_FACTORY,
                    "/type",
                    "No block entity factory is registered as '" + definition.beType() + "'",
                    "Register the block entity factory before starting strict preparation."
            );
        }
    }

    /**
     * Reports a block-entity type registry claim in the host block's namespace, with {@code _be}
     * appended to the host path.
     * @param definition parsed embedded definition
     * @param context context used to normalize the host ID and attribute the claim
     * @return singleton claim, or an empty list when the normalized host ID is invalid
     */
    @Override
    public List<RegistryClaim> claims(BlockEntityDef definition, ValidationContext context) {
        ResourceLocation parent = ResourceLocation.tryParse(
                EffectiveId.of(context.hostModId(), definition.parentBlockId())
        );
        if (parent == null) return List.of();
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                parent.getNamespace(),
                parent.getPath() + "_be"
        );
        return List.of(context.claim("minecraft:block_entity_type", id));
    }

    /**
     * Creates the block-entity registration through the configured factory, attaches it to the
     * host registration, and indexes it under the host ID. Missing hosts or factories are logged
     * and skipped. Factory or registration failures propagate in strict mode and are logged otherwise.
     * @param definition parsed embedded definition
     * @param baseContext registration context holding the host block
     * @throws ClassCastException if the context is not a {@link RegBuildContext}
     */
    @Override
    public void apply(BlockEntityDef definition, BuildContext baseContext) {
        RegBuildContext context = (RegBuildContext) baseContext;
        String parentBlockId = definition.parentBlockId();

        Reg<?, Block> blockReg = context.getBlockReg(parentBlockId);
        if (blockReg == null) {
            LOGGER.warn("Block '{}' not found for block entity association", parentBlockId);
            return;
        }

        FactoryRegistry.BlockEntityFactory factory = FactoryRegistry.getBlockEntityFactory(definition.beType());
        if (factory == null) {
            LOGGER.warn("Unknown block entity type '{}' for block '{}', registered types: {}",
                definition.beType(), parentBlockId, FactoryRegistry.getBlockEntityTypes());
            return;
        }

        String[] parts = parentBlockId.split(":", 2);
        String beName = parts.length > 1 ? parts[1] + "_be" : parentBlockId + "_be";

        try {
            Reg<?, ?> beReg = factory.create(beName, () -> new Block[]{blockReg.getEntry()}, definition.params());
            blockReg.addChild(beReg);
            context.putReg(getTypeName(), parentBlockId, beReg);
            LOGGER.debug("Attached block entity '{}' to block '{}'", beName, parentBlockId);
        } catch (RuntimeException e) {
            if (context.isStrict()) throw e;
            LOGGER.warn("Failed to apply block entity for '{}': {}",
                parentBlockId, e.getMessage());
            LOGGER.debug("Full stack trace", e);
        }
    }
    private static final class EmbeddedInput {
        String id;
        JsonObject blockEntity;
        com.google.gson.JsonElement stateMachine;
    }
    private static final class ParamsInput { JsonObject params; }
}
