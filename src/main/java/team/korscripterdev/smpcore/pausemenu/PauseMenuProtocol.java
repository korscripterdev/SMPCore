package team.korscripterdev.smpcore.pausemenu;

import io.netty.channel.Channel;
import io.papermc.paper.connection.PlayerCommonConnection;
import io.papermc.paper.dialog.Dialog;
import org.bukkit.Bukkit;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The server internals the per-player pause-screen menu needs. Paper has no API for what one connection receives
 * of the dialog registry, so these are found by name. Paper runs with Mojang's names, which are the names below;
 * {@link #load} fails when one is missing, and the menu then stays as registered, in the server language.
 *
 * <p>What is used, all checked against Minecraft 26.2:
 * <ul>
 *   <li>{@code ClientboundRegistryDataPacket(registry, entries)}: the configuration-phase packet with one registry.
 *       Each {@code PackedRegistryEntry(id, Optional<Tag> data)} holds the entry as NBT, unless the client already
 *       has it from a known data pack. An entry's position in the list is its network id.</li>
 *   <li>{@code ClientboundUpdateTagsPacket(Map<registry, NetworkPayload>)}: tags as lists of network ids. The client
 *       accepts it during configuration and during play, and replaces the tags of each registry it contains.</li>
 *   <li>{@code Dialog.DIRECT_CODEC}: the codec the server itself writes registry dialogs with.</li>
 * </ul>
 */
final class PauseMenuProtocol {

    /** Name of our handler in the connection's Netty pipeline. */
    static final String HANDLER = "smpcore_pause_menu";
    /** Vanilla's handler at the end of the pipeline; ours goes right before it, where packets are still objects. */
    private static final String PACKET_HANDLER = "packet_handler";

    private final Object registryOps;
    private final Object dialogCodec;
    private final Method encodeStart;
    private final Method getOrThrow;
    private final Method toMinecraftHolder;
    private final Method holderValue;
    private final Object dialogRegistry;

    private final Class<?> registryDataPacket;
    private final Method registryOf;
    private final Method entriesOf;
    private final Constructor<?> newRegistryData;
    private final Method entryId;
    private final Method entryData;
    private final Constructor<?> newEntry;
    private final Method namespace;
    private final Method path;

    private final Class<?> tagsPacket;
    private final Method tagsOf;
    private final Constructor<?> newTagsPacket;
    private final Field payloadTags;
    private final Constructor<?> newPayload;
    private final Constructor<?> newIntList;
    private final Method serializeTags;
    private final Object layeredRegistries;

    private final Field packetListener;
    private final Field connectionField;
    private final Field channelField;
    private final Method send;

    private PauseMenuProtocol(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> serverClass = Class.forName("net.minecraft.server.MinecraftServer", true, loader);
        Object server = serverClass.getMethod("getServer").invoke(null);
        Object registryAccess = serverClass.getMethod("registryAccess").invoke(server);
        layeredRegistries = serverClass.getMethod("registries").invoke(server);
        Class<?> dynamicOps = Class.forName("com.mojang.serialization.DynamicOps", true, loader);
        Object nbtOps = Class.forName("net.minecraft.nbt.NbtOps", true, loader).getField("INSTANCE").get(null);
        registryOps = Class.forName("net.minecraft.core.HolderLookup$Provider", true, loader)
                .getMethod("createSerializationContext", dynamicOps).invoke(registryAccess, nbtOps);

        Class<?> minecraftDialog = Class.forName("net.minecraft.server.dialog.Dialog", true, loader);
        dialogCodec = minecraftDialog.getField("DIRECT_CODEC").get(null);
        encodeStart = Class.forName("com.mojang.serialization.Encoder", true, loader)
                .getMethod("encodeStart", dynamicOps, Object.class);
        getOrThrow = Class.forName("com.mojang.serialization.DataResult", true, loader).getMethod("getOrThrow");
        toMinecraftHolder = Class.forName("io.papermc.paper.dialog.PaperDialog", true, loader)
                .getMethod("bukkitToMinecraftHolder", Dialog.class);
        holderValue = Class.forName("net.minecraft.core.Holder", true, loader).getMethod("value");
        dialogRegistry = Class.forName("net.minecraft.core.registries.Registries", true, loader).getField("DIALOG").get(null);

        Class<?> resourceKey = Class.forName("net.minecraft.resources.ResourceKey", true, loader);
        registryDataPacket = Class.forName("net.minecraft.network.protocol.configuration.ClientboundRegistryDataPacket", true, loader);
        registryOf = registryDataPacket.getMethod("registry");
        entriesOf = registryDataPacket.getMethod("entries");
        newRegistryData = registryDataPacket.getConstructor(resourceKey, List.class);
        Class<?> entry = Class.forName("net.minecraft.core.RegistrySynchronization$PackedRegistryEntry", true, loader);
        Class<?> identifier = Class.forName("net.minecraft.resources.Identifier", true, loader);
        entryId = entry.getMethod("id");
        entryData = entry.getMethod("data");
        newEntry = entry.getConstructor(identifier, Optional.class);
        namespace = identifier.getMethod("getNamespace");
        path = identifier.getMethod("getPath");

        tagsPacket = Class.forName("net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket", true, loader);
        tagsOf = tagsPacket.getMethod("getTags");
        newTagsPacket = tagsPacket.getConstructor(Map.class);
        Class<?> payload = Class.forName("net.minecraft.tags.TagNetworkSerialization$NetworkPayload", true, loader);
        payloadTags = payload.getDeclaredField("tags");
        payloadTags.setAccessible(true);
        newPayload = payload.getConstructor(Map.class);
        newIntList = Class.forName("it.unimi.dsi.fastutil.ints.IntArrayList", true, loader).getConstructor(int[].class);
        serializeTags = Class.forName("net.minecraft.tags.TagNetworkSerialization", true, loader)
                .getMethod("serializeTagsToNetwork", Class.forName("net.minecraft.core.LayeredRegistryAccess", true, loader));

        packetListener = Class.forName("io.papermc.paper.connection.PaperCommonConnection", true, loader)
                .getDeclaredField("packetListener");
        packetListener.setAccessible(true);
        connectionField = Class.forName("net.minecraft.server.network.ServerCommonPacketListenerImpl", true, loader)
                .getField("connection");
        Class<?> connection = Class.forName("net.minecraft.network.Connection", true, loader);
        channelField = connection.getField("channel");
        send = connection.getMethod("send", Class.forName("net.minecraft.network.protocol.Packet", true, loader));
    }

    /** Finds everything up front, so a server without one of these fails here instead of while a player joins. */
    static PauseMenuProtocol load() throws ReflectiveOperationException {
        return new PauseMenuProtocol(Bukkit.getServer().getClass().getClassLoader());
    }

    /** The NBT the server would send for this dialog as a registry entry. */
    Object encode(Dialog dialog) throws ReflectiveOperationException {
        Object value = holderValue.invoke(toMinecraftHolder.invoke(null, dialog));
        return getOrThrow.invoke(encodeStart.invoke(dialogCodec, registryOps, value));
    }

    /** The entries of a dialog registry packet, or null for any other message. */
    @SuppressWarnings("unchecked")
    List<Object> dialogEntries(Object message) throws ReflectiveOperationException {
        if (!registryDataPacket.isInstance(message) || !dialogRegistry.equals(registryOf.invoke(message))) {
            return null;
        }
        return (List<Object>) entriesOf.invoke(message);
    }

    /** Namespace and path of a registry entry. */
    String[] key(Object entry) throws ReflectiveOperationException {
        Object id = entryId.invoke(entry);
        return new String[]{(String) namespace.invoke(id), (String) path.invoke(id)};
    }

    /** The same entry with other NBT. */
    Object withData(Object entry, Object nbt) throws ReflectiveOperationException {
        return newEntry.newInstance(entryId.invoke(entry), Optional.of(nbt));
    }

    boolean hasData(Object entry) throws ReflectiveOperationException {
        return ((Optional<?>) entryData.invoke(entry)).isPresent();
    }

    Object dialogRegistryPacket(List<Object> entries) throws ReflectiveOperationException {
        return newRegistryData.newInstance(dialogRegistry, entries);
    }

    /**
     * The dialog tags of a tags packet, by tag id, as network ids; null when the message is not a tags packet or
     * holds no dialog tags.
     */
    Map<Object, int[]> dialogTags(Object message) throws ReflectiveOperationException {
        if (!tagsPacket.isInstance(message)) {
            return null;
        }
        Object payload = ((Map<?, ?>) tagsOf.invoke(message)).get(dialogRegistry);
        if (payload == null) {
            return null;
        }
        Map<Object, int[]> tags = new LinkedHashMap<>();
        for (Map.Entry<?, ?> tag : ((Map<?, ?>) payloadTags.get(payload)).entrySet()) {
            List<?> ids = (List<?>) tag.getValue();
            int[] values = new int[ids.size()];
            for (int i = 0; i < values.length; i++) {
                values[i] = (Integer) ids.get(i);
            }
            tags.put(tag.getKey(), values);
        }
        return tags;
    }

    /** The same tags packet with the dialog tags replaced; the other registries' tags are passed on unchanged. */
    Object withDialogTags(Object message, Map<Object, int[]> dialogTags) throws ReflectiveOperationException {
        Map<Object, Object> lists = new LinkedHashMap<>();
        for (Map.Entry<Object, int[]> tag : dialogTags.entrySet()) {
            lists.put(tag.getKey(), newIntList.newInstance((Object) tag.getValue()));
        }
        Map<Object, Object> registries = new LinkedHashMap<>((Map<?, ?>) tagsOf.invoke(message));
        registries.put(dialogRegistry, newPayload.newInstance(lists));
        return newTagsPacket.newInstance(registries);
    }

    /** A tags packet with only the server's current dialog tags, for resending the pause-screen tag during play. */
    Object dialogTagsPacket() throws ReflectiveOperationException {
        Object payload = ((Map<?, ?>) serializeTags.invoke(null, layeredRegistries)).get(dialogRegistry);
        if (payload == null) {
            throw new IllegalStateException("the server sends no dialog tags");
        }
        Map<Object, Object> registries = new LinkedHashMap<>();
        registries.put(dialogRegistry, payload);
        return newTagsPacket.newInstance(registries);
    }

    void send(PlayerCommonConnection connection, Object packet) throws ReflectiveOperationException {
        send.invoke(minecraftConnection(connection), packet);
    }

    Channel channel(PlayerCommonConnection connection) throws ReflectiveOperationException {
        return (Channel) channelField.get(minecraftConnection(connection));
    }

    private Object minecraftConnection(PlayerCommonConnection connection) throws ReflectiveOperationException {
        return connectionField.get(packetListener.get(connection));
    }

    /**
     * Puts {@code handler} into the connection's pipeline unless one is already there. It sits before the packet
     * handler, so it sees every packet the server writes, as objects, before they are encoded.
     *
     * @return false when the pipeline does not look like vanilla's
     */
    static boolean install(Channel channel, io.netty.channel.ChannelHandler handler) {
        if (channel.pipeline().get(HANDLER) != null) {
            return true;
        }
        if (channel.pipeline().get(PACKET_HANDLER) == null) {
            return false;
        }
        channel.pipeline().addBefore(PACKET_HANDLER, HANDLER, handler);
        return true;
    }

    static void uninstall(Channel channel) {
        if (channel.pipeline().get(HANDLER) != null) {
            channel.pipeline().remove(HANDLER);
        }
    }

    /** Copies a list so entries can be replaced; the server's own list may be unmodifiable. */
    static List<Object> copy(List<Object> entries) {
        return new ArrayList<>(entries);
    }
}
