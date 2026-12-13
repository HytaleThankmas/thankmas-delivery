package acorn.thankmasdelivery.component;

import acorn.thankmasdelivery.ThankmasDeliveryPlugin;
import acorn.thankmasdelivery.persistence.DeliveryAccount;
import acorn.thankmasdelivery.persistence.DeliveryStore;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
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
    private final DeliveryAccount account;

    public DeliveryPointsComponent(DeliveryStore store, UUID owner) {
        this(store.account(owner));
    }

    private DeliveryPointsComponent(DeliveryAccount account) {
        this.account = account;
    }

    public DeliveryPointsComponent() {
        this(0);
    }

    public DeliveryPointsComponent(int points) {
        this.account = null;
        this.points = Math.max(0, points);
    }

    public synchronized int getPoints() {
        return account != null ? account.points() : points;
    }

    public synchronized void setPoints(int points) {
        if (account != null) account.setPoints(points);
        else this.points = Math.max(0, points);
    }

    public synchronized boolean addPoints(int amount) {
        if (account != null) return account.addPoints(amount);
        if (amount <= 0) {
            return false;
        }
        this.points = (int) Math.min(Integer.MAX_VALUE, (long) this.points + amount);
        return true;
    }

    public synchronized boolean removePoints(int amount) {
        if (account != null) return account.tryRemovePoints(amount);
        if (amount <= 0 || points < amount) {
            return false;
        }
        this.points -= amount;
        return true;
    }

    public boolean hasPoints(int amount) {
        return amount >= 0 && getPoints() >= amount;
    }

    @Nonnull
    @Override
    public synchronized DeliveryPointsComponent clone() {
        return account != null ? new DeliveryPointsComponent(account) : new DeliveryPointsComponent(this.points);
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
