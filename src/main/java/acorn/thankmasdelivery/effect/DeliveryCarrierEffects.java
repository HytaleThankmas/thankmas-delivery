package acorn.thankmasdelivery.effect;

import acorn.thankmasdelivery.component.DeliveryAssignmentState;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** Applies temporary base-speed changes and restores only settings still owned by this delivery. */
public final class DeliveryCarrierEffects {
    private DeliveryCarrierEffects() { }

    public static void setSpeed(Ref<EntityStore> ref, DeliveryAssignmentState state, float multiplier,
        ComponentAccessor<EntityStore> accessor) {
        MovementManager manager = accessor.getComponent(ref, MovementManager.getComponentType());
        PlayerRef player = accessor.getComponent(ref, PlayerRef.getComponentType());
        if (manager == null || manager.getSettings() == null || player == null) {
            return;
        }
        var settings = manager.getSettings();
        if (state.ownedBaseSpeed != null && Float.compare(settings.baseSpeed, state.ownedBaseSpeed) != 0) {
            state.effectConflict = true;
            return;
        }
        if (state.previousBaseSpeed == null) {
            state.previousBaseSpeed = settings.baseSpeed;
        }
        float speed = state.previousBaseSpeed * multiplier;
        state.ownedBaseSpeed = speed;
        if (Float.compare(settings.baseSpeed, speed) != 0) {
            settings.baseSpeed = speed;
            manager.update(player.getPacketHandler());
        }
    }

    public static void restoreSpeed(Ref<EntityStore> ref, DeliveryAssignmentState state,
        ComponentAccessor<EntityStore> accessor) {
        MovementManager manager = accessor.getComponent(ref, MovementManager.getComponentType());
        PlayerRef player = accessor.getComponent(ref, PlayerRef.getComponentType());
        if (manager != null && manager.getSettings() != null && state.previousBaseSpeed != null
            && state.ownedBaseSpeed != null && Float.compare(manager.getSettings().baseSpeed, state.ownedBaseSpeed) == 0) {
            manager.getSettings().baseSpeed = state.previousBaseSpeed;
            if (player != null) {
                manager.update(player.getPacketHandler());
            }
        }
        state.previousBaseSpeed = null;
        state.ownedBaseSpeed = null;
    }
}
