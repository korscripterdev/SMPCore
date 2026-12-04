package team.korscripterdev.smpcore.component;

import com.destroystokyo.paper.profile.ProfileProperty;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Text components that render a player's face, using the native player head object component.
 * The skin textures the server already knows are included so clients do not need to look them up.
 */
public final class PlayerHeads {

    private PlayerHeads() {
    }

    public static Component of(Player player) {
        List<PlayerHeadObjectContents.ProfileProperty> properties = new ArrayList<>();
        for (ProfileProperty property : player.getPlayerProfile().getProperties()) {
            if (property.getName().equals("textures")) {
                properties.add(property.isSigned()
                        ? PlayerHeadObjectContents.property(property.getName(), property.getValue(), property.getSignature())
                        : PlayerHeadObjectContents.property(property.getName(), property.getValue()));
            }
        }
        PlayerHeadObjectContents.Builder builder = ObjectContents.playerHead().id(player.getUniqueId()).hat(true);
        if (PlayerHeadObjectContents.isValidName(player.getName())) {
            builder.name(player.getName());
        }
        if (!properties.isEmpty()) {
            builder.profileProperties(properties);
        }
        return Component.object(builder.build());
    }

    /** Head of a player who may be offline; the client resolves the skin from the UUID. */
    public static Component of(UUID uuid) {
        return Component.object(ObjectContents.playerHead(uuid));
    }
}
