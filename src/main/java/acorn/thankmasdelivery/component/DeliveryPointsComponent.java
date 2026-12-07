package acorn.thankmasdelivery.component;

import acorn.thankmasdelivery.ThankmasDeliveryPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import acorn.thankmasdelivery.persistence.DeliveryStore;
import java.util.UUID;

public class DeliveryPointsComponent implements Component<EntityStore> {

    private static ComponentType<EntityStore, DeliveryPointsComponent> componentType;

    public static ComponentType<EntityStore, DeliveryPointsComponent> getComponentType() {
        return componentType;
    }

    public static void setComponentType(ComponentType<EntityStore, DeliveryPointsComponent> type) {
        componentType = type;
    }

    private int points = 0;
    private DeliveryStore store;
    private UUID owner;

    public DeliveryPointsComponent(DeliveryStore store, UUID owner) {
        this.store = store;
        this.owner = owner;
    }

    public DeliveryPointsComponent() {
    }

    public DeliveryPointsComponent(int points) {
        this.points = Math.max(0, points);
    }

    public int getPoints() {
        return store != null ? store.points(owner) : points;
    }

    public void setPoints(int points) {
        if (store != null) store.updatePoints(owner, old -> Math.max(0, points));
        else this.points = Math.max(0, points);
    }

    public boolean addPoints(int amount) {
        if (amount <= 0) {
            return false;
        }
        if (store != null) store.updatePoints(owner, old -> (int) Math.min(Integer.MAX_VALUE, (long) old + amount));
        else this.points = (int) Math.min(Integer.MAX_VALUE, (long) this.points + amount);
        return true;
    }

    public boolean removePoints(int amount) {
        if (amount <= 0 || getPoints() < amount) {
            return false;
        }
        if (store != null) store.updatePoints(owner, old -> Math.max(0, old - amount));
        else this.points -= amount;
        return true;
    }

    public boolean hasPoints(int amount) {
        return amount >= 0 && getPoints() >= amount;
    }

    @Nonnull
    @Override
    public DeliveryPointsComponent clone() {
        return store != null ? new DeliveryPointsComponent(store, owner) : new DeliveryPointsComponent(this.points);
    }

    public static void ensurePoints(Ref<EntityStore> ref, ComponentAccessor<EntityStore> accessor, int initialPoints) {
        if (componentType != null && accessor.getComponent(ref, componentType) == null) {
            PlayerRef player = accessor.getComponent(ref, PlayerRef.getComponentType());
            if (player == null) throw new IllegalStateException("Delivery points require a player");
            accessor.putComponent(ref, componentType,
                ThankmasDeliveryPlugin.get().deliveryService().createPointsComponent(player.getUuid()));
        }
    }

    public static int getPoints(Ref<EntityStore> ref, ComponentAccessor<EntityStore> accessor) {
        if (componentType == null) return 0;
        DeliveryPointsComponent comp = accessor.getComponent(ref, componentType);
        return comp != null ? comp.getPoints() : 0;
    }
}
