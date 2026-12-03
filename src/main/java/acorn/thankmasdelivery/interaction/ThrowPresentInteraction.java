package acorn.thankmasdelivery.interaction;

import acorn.thankmasdelivery.service.DeliveryService;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;

/** Starts the same parcel throw used by Butterfingers. */
public final class ThrowPresentInteraction extends ServerOnlyInteraction {
    private final DeliveryService deliveryService;

    public ThrowPresentInteraction(DeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    public static BuilderCodec<ThrowPresentInteraction> codec(DeliveryService deliveryService) {
        return BuilderCodec.builder(ThrowPresentInteraction.class,
            () -> new ThrowPresentInteraction(deliveryService), SimpleInstantInteraction.CODEC).build();
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
        @Nonnull CooldownHandler cooldownHandler) {
        CommandBuffer<EntityStore> commandBuffer = context.getCommandBuffer();
        if (commandBuffer == null || !deliveryService.throwPresent(context.getEntity(), commandBuffer)) {
            context.getState().state = InteractionState.Failed;
        }
    }
}
