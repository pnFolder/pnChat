package ru.privatenull.integration.discord;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import ru.privatenull.integration.Log;
import ru.privatenull.pnChatPlugin;

/**
 * Мост между pnChat и Discord-плагинами. pnChat сам отменяет событие чата, поэтому Discord-плагины
 * (DiscordSRV по умолчанию учитывает отменённые события) не видят сообщения игроков. Мост передаёт им
 * уже прошедшее модерацию сообщение явно, с указанием канала pnChat.
 */
public interface DiscordBridge {

    DiscordBridge NONE = new DiscordBridge() {
        @Override
        public void forward(Player sender, String pnChannel, String message) {
        }

        @Override
        public void close() {
        }
    };

    /**
     * @param pnChannel канал pnChat: local, global или admin
     * @param message   сообщение игрока после модерации (без форматирования pnChat)
     */
    void forward(Player sender, String pnChannel, String message);

    void close();

    static DiscordBridge create(pnChatPlugin plugin) {
        if (!plugin.getConfig().getBoolean("discordsrv.enabled")) {
            return NONE;
        }
        Plugin discordSrv = plugin.getServer().getPluginManager().getPlugin("DiscordSRV");
        if (discordSrv == null || !discordSrv.isEnabled()) {
            return NONE;
        }
        try {
            DiscordBridge bridge = new DiscordSrvBridge(plugin);
            Log.info("Интеграция с DiscordSRV включена.");
            return bridge;
        } catch (Throwable failure) {
            Log.error("Не удалось подключиться к DiscordSRV, сообщения не будут уходить в Discord.", failure);
            return NONE;
        }
    }
}
