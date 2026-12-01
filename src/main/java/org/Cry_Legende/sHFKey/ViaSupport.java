package org.Cry_Legende.sHFKey;

import com.viaversion.viaversion.api.Via;
import org.bukkit.entity.Player;

/**
 * Seule classe qui touche à ViaVersion : sans lui elle n'est jamais chargée.
 */
final class ViaSupport {

    private ViaSupport() {
    }

    /**
     * Version de protocole du client, ou 0 si ViaVersion ne la connaît pas (ou si une mise à jour de ViaVersion a changé
     * son API : le joueur est alors traité comme un client récent).
     */
    static int protocol(Player player) {
        try {
            return Via.getAPI().getPlayerVersion(player.getUniqueId());
        } catch (RuntimeException | LinkageError e) {
            return 0;
        }
    }
}
