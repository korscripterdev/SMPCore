package team.korscripterdev.smpcore.pausemenu;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

import java.util.UUID;

/**
 * Sits in one player's connection and hands every outgoing packet to {@link PauseMenus}, which replaces the dialog
 * registry and the dialog tags with that player's. Anything that goes wrong sends the packet unchanged.
 */
final class PauseMenuHandler extends ChannelOutboundHandlerAdapter {

    private final PauseMenus menus;
    private final UUID player;

    PauseMenuHandler(PauseMenus menus, UUID player) {
        this.menus = menus;
        this.player = player;
    }

    @Override
    public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
        super.write(context, menus.rewrite(player, message), promise);
    }
}
