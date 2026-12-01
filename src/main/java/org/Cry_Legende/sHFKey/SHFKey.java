package org.Cry_Legende.sHFKey;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.regions.RegionContainer;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.Cry_Legende.sHFKey.network.DisabledDatabase;
import org.Cry_Legende.sHFKey.network.NetworkFKey;
import org.Cry_Legende.sHFKey.network.NetworkLink;
import org.Cry_Legende.sHFKey.network.ShNetworkLink;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

public class SHFKey extends JavaPlugin implements Listener, TabExecutor {
    private RegionContainer regionContainer;

    // Gestion du data.yml
    private File dataFile;
    private FileConfiguration dataConfig;
    // Joueurs ayant désactivé le plugin, en mémoire pour ne pas relire data.yml à chaque touche
    // (lu aussi par PlaceholderAPI, qui peut interroger depuis un autre fil)
    private final Set<String> disabledPlayers = Collections.synchronizedSet(new LinkedHashSet<>());
    // Non nul seulement avec SHNetwork : les joueurs désactivés vivent alors dans la base partagée
    private NetworkFKey network;
    // Remplacés par /shfkey reload
    private volatile YamlConfiguration config = new YamlConfiguration();
    private volatile YamlConfiguration messages = new YamlConfiguration();
    // Liste d'actions propre au serveur : les actions d'exemple du jar n'y sont jamais ajoutées
    private static final String[] CONTENUS_CONFIG = {"actions"};
    // Posé sur le joueur quand il a lu la phrase « astuce » : elle ne revient plus (données du joueur, ce serveur)
    private NamespacedKey hintSeen;
    // Idem pour la phrase « astuce-menu » (mode menu rapide)
    private NamespacedKey menuHintSeen;
    // Choix du joueur entre menu rapide et téléportation directe (« rien » = liste des joueurs désactivés)
    private NamespacedKey modeKey;
    private boolean viaVersion;

    /** Ce que fait la touche F pour un joueur. */
    public enum Mode {
        /** Les commandes « menu-commands » de l'action (le menu d'actions rapides). */
        MENU("menu"),
        /** Les commandes « commands » de l'action (la téléportation d'avant). */
        TELEPORTATION("teleportation"),
        /** SHFKey ne fait rien : la touche échange les objets des deux mains, comme sans le serveur. */
        RIEN("rien");

        final String id;

        Mode(String id) {
            this.id = id;
        }

        Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }

        static Mode parse(String text) {
            switch (text.toLowerCase(Locale.ROOT)) {
                case "menu": return MENU;
                case "teleportation": case "téléportation": case "tp": return TELEPORTATION;
                case "rien": case "off": case "aucun": return RIEN;
                default: return null;
            }
        }
    }

    @Override
    public void onEnable() {
        // config.yml, complété par les options nouvelles du jar
        loadConfigFile();
        hintSeen = new NamespacedKey(this, "astuce-vue");
        menuHintSeen = new NamespacedKey(this, "astuce-menu-vue");
        modeKey = new NamespacedKey(this, "mode");
        viaVersion = Bukkit.getPluginManager().isPluginEnabled("ViaVersion");

        // Initialisation data.yml
        createDataFile();
        loadMessages();
        enableNetwork();

        // Events & Commandes
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("shfkey").setExecutor(this);
        getCommand("shfkey").setTabCompleter(this);

        // Hook WorldGuard
        initializeWorldGuard();

        // Hook PlaceholderAPI
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new SHFKeyExpansion(this).register();
        } else {
            getLogger().warning("PlaceholderAPI non trouvé. Les placeholders ne fonctionneront pas.");
        }
    }

    @Override
    public void onDisable() {
        if (network != null) {
            network.stop();
        }
    }

    /**
     * Passe en mode réseau si SHNetwork est installé et 'reseau.actif' est vrai. Les classes qui touchent à SHNetwork
     * ne sont chargées qu'ici : sans lui, le plugin se comporte exactement comme avant.
     */
    private void enableNetwork() {
        if (!getConfig().getBoolean("reseau.actif", true)) return;
        if (!Bukkit.getPluginManager().isPluginEnabled("SHNetwork")) return;
        DisabledDatabase db = null;
        try {
            NetworkLink link = ShNetworkLink.open();
            db = new DisabledDatabase(
                getConfig().getString("reseau.base-de-donnees.url"),
                getConfig().getString("reseau.base-de-donnees.utilisateur"),
                getConfig().getString("reseau.base-de-donnees.mot-de-passe"),
                Math.max(250, getConfig().getInt("reseau.base-de-donnees.delai-ms", 3000)));
            db.createTable();
            Duration wait = Duration.ofSeconds(Math.max(1, getConfig().getInt("reseau.attente-max-secondes", 10)));
            NetworkFKey net = new NetworkFKey(this, disabledPlayers, db, link, wait);
            // la base fait foi : la liste de data.yml n'est reprise que par /shfkey import
            disabledPlayers.clear();
            net.start();
            network = net;
            getLogger().info("SHNetwork détecté : la liste des joueurs désactivés est partagée entre les serveurs (base partagée).");
        } catch (Exception | LinkageError e) {
            if (db != null) db.close();
            getLogger().log(Level.SEVERE, "SHNetwork présent mais inutilisable, liste des joueurs désactivés locale à ce serveur : " + e);
            // la liste de data.yml reste la référence
            disabledPlayers.clear();
            disabledPlayers.addAll(dataConfig.getStringList("disabled-players"));
        }
    }

    @Override
    public @NotNull FileConfiguration getConfig() {
        return config;
    }

    /** Lit config.yml au démarrage. Illisible : les valeurs du jar sont utilisées et l'erreur est écrite dans la console. */
    private void loadConfigFile() {
        try {
            config = FichierConfig.charger(this, "config.yml", CONTENUS_CONFIG);
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe("config.yml illisible, valeurs livrées utilisées : " + oneLine(e));
            YamlConfiguration jar = new YamlConfiguration();
            jar.setDefaults(jarFile("config.yml"));
            config = jar;
        }
    }

    /** Lit messages.yml au démarrage. Illisible : les textes du jar sont utilisés et l'erreur est écrite dans la console. */
    private void loadMessages() {
        try {
            messages = readMessages();
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe("messages.yml illisible, textes livrés utilisés : " + oneLine(e));
            YamlConfiguration jar = new YamlConfiguration();
            jar.setDefaults(jarMessages());
            messages = jar;
        }
    }

    /**
     * messages.yml sans rien remplacer, complété par les textes nouveaux du jar, avec les valeurs du jar pour toute clé
     * encore absente du fichier du serveur.
     */
    private YamlConfiguration readMessages() throws IOException, InvalidConfigurationException {
        return FichierConfig.charger(this, "messages.yml");
    }

    private YamlConfiguration jarMessages() {
        return jarFile("messages.yml");
    }

    private YamlConfiguration jarFile(String name) {
        try (InputStreamReader defaults = new InputStreamReader(Objects.requireNonNull(getResource(name)), StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(defaults);
        } catch (Exception e) {
            getLogger().log(Level.WARNING, name + " de référence illisible : " + e.getMessage());
            return new YamlConfiguration();
        }
    }

    private static String oneLine(Exception e) {
        // FichierConfig met le nom du fichier devant l'erreur : l'erreur d'origine est dans la cause
        Throwable shown = e.getCause() instanceof InvalidConfigurationException cause ? cause : e;
        String message = shown.getMessage() == null ? shown.getClass().getSimpleName() : shown.getMessage();
        return message.replaceAll("\\s*\\R\\s*", " ").trim();
    }

    /**
     * Relit config.yml (actions) et messages.yml. Les deux fichiers sont lus avant de remplacer quoi que ce soit : si l'un
     * est invalide, l'ancienne configuration reste active. data.yml, la base et la liste des joueurs désactivés ne sont pas
     * touchés ; la section reseau n'est lue qu'au démarrage.
     *
     * @return null si tout est rechargé, sinon le fichier et l'erreur
     */
    private String reloadAll() {
        YamlConfiguration loadedConfig;
        try {
            loadedConfig = FichierConfig.charger(this, "config.yml", CONTENUS_CONFIG);
        } catch (IOException | InvalidConfigurationException e) {
            return "config.yml : " + oneLine(e);
        }
        YamlConfiguration loaded;
        try {
            loaded = readMessages();
        } catch (IOException | InvalidConfigurationException e) {
            return "messages.yml : " + oneLine(e);
        }
        config = loadedConfig;
        messages = loaded;
        return null;
    }

    /** Texte de messages.yml (celui du jar si la clé manque dans le fichier du serveur), couleurs appliquées. */
    private String getMessage(String key) {
        String text = messages.getString(key);
        return ChatColor.translateAlternateColorCodes('&', text == null ? key : text);
    }

    /**
     * La première fois qu'une action lance des commandes pour ce joueur, la phrase « astuce » (téléportation) ou
     * « astuce-menu » (menu rapide). Vide : jamais.
     */
    private void showHintOnce(Player player, boolean menu) {
        String hint = getMessage(menu ? "astuce-menu" : "astuce");
        NamespacedKey seen = menu ? menuHintSeen : hintSeen;
        if (hint.isEmpty() || player.getPersistentDataContainer().has(seen, PersistentDataType.BYTE)) return;
        player.getPersistentDataContainer().set(seen, PersistentDataType.BYTE, (byte) 1);
        player.sendMessage(hint);
    }

    // --- MODE DE LA TOUCHE (menu rapide, téléportation, rien) ---

    /** Le mode du joueur : rien s'il est dans la liste des désactivés, sinon son choix, sinon le mode par défaut. */
    public Mode modeOf(Player player) {
        if (!isPluginEnabledFor(player)) return Mode.RIEN;
        String stored = player.getPersistentDataContainer().get(modeKey, PersistentDataType.STRING);
        Mode mode = stored == null ? null : Mode.parse(stored);
        if (mode == Mode.MENU || mode == Mode.TELEPORTATION) return mode;
        return defaultMode(player);
    }

    /**
     * Mode d'un joueur qui n'a rien choisi : menu rapide s'il est arrivé sur ce serveur à partir de « menu.nouveaux-depuis »
     * (heure de Paris), téléportation sinon. Date vide : menu pour tous. « menu.actif: false » : téléportation pour tous.
     */
    private Mode defaultMode(Player player) {
        if (!getConfig().getBoolean("menu.actif", true)) return Mode.TELEPORTATION;
        String since = getConfig().getString("menu.nouveaux-depuis", "").trim();
        if (since.isEmpty()) return Mode.MENU;
        long threshold;
        try {
            threshold = LocalDate.parse(since).atStartOfDay(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return Mode.TELEPORTATION;
        }
        long first = player.getFirstPlayed();
        return first == 0 || first >= threshold ? Mode.MENU : Mode.TELEPORTATION;
    }

    /** Enregistre le mode : rien passe par la liste des désactivés, menu et téléportation par les données du joueur. */
    public void setMode(Player player, Mode mode) {
        if (mode == Mode.RIEN) {
            if (isPluginEnabledFor(player)) setPluginEnabledFor(player, false);
            return;
        }
        player.getPersistentDataContainer().set(modeKey, PersistentDataType.STRING, mode.id);
        if (!isPluginEnabledFor(player)) setPluginEnabledFor(player, true);
    }

    /** Le client sait afficher un dialogue (1.21.6 et plus). Sans ViaVersion, ou version inconnue : oui. */
    private boolean supportsDialogs(Player player) {
        if (!viaVersion) return true;
        int protocol = ViaSupport.protocol(player);
        return protocol <= 0 || protocol >= 771;
    }

    private String modeName(Mode mode) {
        return getMessage("mode-nom-" + mode.id);
    }

    /** /shfkey mode <joueur> [menu|teleportation|rien|suivant] : montre ou change le mode d'un joueur connecté ici. */
    private void mode(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(getMessage("usage-mode"));
            return;
        }
        Player target = Bukkit.getPlayer(args[1]);
        if (target == null) {
            sender.sendMessage(getMessage("player-not-found"));
            return;
        }
        Mode current = modeOf(target);
        if (args.length < 3) {
            sender.sendMessage(getMessage("mode-actuel").replace("%player%", target.getName()).replace("%mode%", modeName(current)));
            return;
        }
        String asked = args[2].toLowerCase(Locale.ROOT);
        Mode mode = asked.equals("suivant") || asked.equals("next") ? current.next() : Mode.parse(asked);
        if (mode == null) {
            sender.sendMessage(getMessage("usage-mode"));
            return;
        }
        setMode(target, mode);
        sender.sendMessage(getMessage("mode-change").replace("%player%", target.getName()).replace("%mode%", modeName(mode)));
    }

    private void initializeWorldGuard() {
        if (getServer().getPluginManager().getPlugin("WorldGuard") != null) {
            regionContainer = WorldGuard.getInstance().getPlatform().getRegionContainer();
        }
    }

    // --- GESTION DES DONNÉES (YAML) ---

    private void createDataFile() {
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            try {
                dataFile.createNewFile();
            } catch (IOException e) {
                getLogger().severe("Impossible de créer data.yml !");
                e.printStackTrace();
            }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
        disabledPlayers.clear();
        disabledPlayers.addAll(dataConfig.getStringList("disabled-players"));
    }

    private void saveData() {
        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            getLogger().severe("Impossible de sauvegarder data.yml !");
        }
    }

    public boolean isPluginEnabledFor(Player player) {
        return !disabledPlayers.contains(player.getUniqueId().toString());
    }

    public void setPluginEnabledFor(Player player, boolean enabled) {
        if (network != null) {
            network.set(player.getUniqueId(), !enabled);
            return;
        }
        String uuid = player.getUniqueId().toString();

        if (enabled) {
            disabledPlayers.remove(uuid);
        } else {
            disabledPlayers.add(uuid);
        }

        List<String> snapshot;
        synchronized (disabledPlayers) {
            snapshot = new ArrayList<>(disabledPlayers);
        }
        dataConfig.set("disabled-players", snapshot);
        saveData();
    }

    /** Message de /shfkey toggle : le nouvel état de SHFKey pour le joueur visé. */
    private String toggleStatus(boolean nowEnabled, String playerName) {
        return getMessage(nowEnabled ? "toggle-enabled" : "toggle-disabled").replace("%player%", playerName);
    }

    /** /shfkey toggle avec SHNetwork : le joueur peut être sur ce serveur ou sur un autre. */
    private void toggleOnNetwork(CommandSender sender, String targetName) {
        Player target = Bukkit.getPlayer(targetName);
        if (target != null) {
            boolean nowDisabled = network.toggle(target.getUniqueId());
            sender.sendMessage(toggleStatus(!nowDisabled, target.getName()));
            return;
        }
        Optional<NetworkLink.Target> remote = network.find(targetName);
        if (remote.isEmpty()) {
            sender.sendMessage(getMessage("player-not-found"));
            return;
        }
        String name = remote.get().name();
        network.toggleRemote(remote.get().uuid(), (nowDisabled, error) -> getServer().getScheduler().runTask(this, () -> {
            if (error != null) {
                sender.sendMessage(getMessage("reseau-erreur").replace("%erreur%", error));
            } else {
                sender.sendMessage(toggleStatus(!nowDisabled, name));
            }
        }));
    }

    /** /shfkey import : reprend la liste de data.yml dans la base partagée (une fois, sans écraser ce qui y est déjà). */
    private void importDisabledPlayers(CommandSender sender) {
        if (network == null) {
            sender.sendMessage(getMessage("reseau-inactif"));
            return;
        }
        network.importFile(dataFile.toPath(), (counts, error) -> {
            if (error != null) {
                sender.sendMessage(getMessage("reseau-import-erreur").replace("%erreur%", error));
            } else {
                sender.sendMessage(getMessage("reseau-import")
                    .replace("%ajoutes%", String.valueOf(counts[0]))
                    .replace("%deja%", String.valueOf(counts[1])));
            }
        });
    }

    // --- COMMANDE ---

    static final String TOGGLE_PERMISSION = "shfkey.admin.toggle";
    static final String IMPORT_PERMISSION = "shfkey.admin.import";
    static final String RELOAD_PERMISSION = "shfkey.admin.reload";
    static final String LIST_PERMISSION = "shfkey.admin.list";
    static final String MODE_PERMISSION = "shfkey.admin.mode";

    /** Sous-commandes que l'expéditeur peut utiliser ; l'import n'est proposé qu'avec SHNetwork. */
    private List<String> allowed(CommandSender sender) {
        List<String> subs = new ArrayList<>();
        if (sender.hasPermission(TOGGLE_PERMISSION)) subs.add("toggle");
        if (network != null && sender.hasPermission(IMPORT_PERMISSION)) subs.add("import");
        if (sender.hasPermission(RELOAD_PERMISSION)) subs.add("reload");
        if (sender.hasPermission(LIST_PERMISSION)) subs.add("list");
        if (sender.hasPermission(MODE_PERMISSION)) subs.add("mode");
        return subs;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        List<String> allowed = allowed(sender);
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        // Sans réseau, l'import reste répondu (reseau-inactif) à qui a le droit de le demander
        boolean importAsked = sub.equals("import") && sender.hasPermission(IMPORT_PERMISSION);
        if (allowed.isEmpty() && !importAsked) {
            sender.sendMessage(getMessage("no-permission"));
            return true;
        }

        if (importAsked) {
            importDisabledPlayers(sender);
        } else if (sub.equals("reload") && allowed.contains("reload")) {
            String error = reloadAll();
            sender.sendMessage(error == null ? getMessage("reloaded") : getMessage("reload-failed").replace("%erreur%", error));
        } else if (sub.equals("list") && allowed.contains("list")) {
            listDisabled(sender);
        } else if (sub.equals("mode") && allowed.contains("mode")) {
            mode(sender, args);
        } else if (sub.equals("toggle") && allowed.contains("toggle")) {
            if (args.length < 2) {
                sender.sendMessage(getMessage("usage-toggle"));
            } else {
                toggle(sender, args[1]);
            }
        } else {
            sender.sendMessage(getMessage("usage").replace("%subs%", String.join("|", allowed)));
        }
        return true;
    }

    private void toggle(CommandSender sender, String targetName) {
        if (network != null) {
            toggleOnNetwork(sender, targetName);
            return;
        }
        Player target = Bukkit.getPlayer(targetName);
        if (target == null) {
            sender.sendMessage(getMessage("player-not-found"));
            return;
        }

        boolean currentState = isPluginEnabledFor(target);
        setPluginEnabledFor(target, !currentState);
        sender.sendMessage(toggleStatus(!currentState, target.getName()));
    }

    /** /shfkey list : les joueurs pour qui SHFKey est désactivé (la base du réseau avec SHNetwork, sinon data.yml). */
    private void listDisabled(CommandSender sender) {
        if (network != null) {
            network.listDisabled((uuids, error) -> getServer().getScheduler().runTask(this, () -> {
                if (error != null) {
                    sender.sendMessage(getMessage("reseau-erreur").replace("%erreur%", error));
                } else {
                    sendDisabledList(sender, uuids);
                }
            }));
            return;
        }
        List<String> snapshot;
        synchronized (disabledPlayers) {
            snapshot = new ArrayList<>(disabledPlayers);
        }
        sendDisabledList(sender, snapshot);
    }

    private void sendDisabledList(CommandSender sender, List<String> uuids) {
        if (uuids.isEmpty()) {
            sender.sendMessage(getMessage("list-none"));
            return;
        }
        int max = Math.max(1, getConfig().getInt("list-max", 50));
        sender.sendMessage(getMessage("list-header").replace("%count%", String.valueOf(uuids.size())));
        for (String text : uuids.subList(0, Math.min(max, uuids.size()))) {
            sender.sendMessage(getMessage("list-line").replace("%player%", displayName(text)));
        }
        if (uuids.size() > max) {
            sender.sendMessage(getMessage("list-more").replace("%count%", String.valueOf(uuids.size() - max)));
        }
    }

    /** Pseudo d'un UUID connu du serveur (jamais de recherche Mojang), sinon l'UUID. */
    private String displayName(String uuidText) {
        try {
            String name = Bukkit.getOfflinePlayer(UUID.fromString(uuidText)).getName();
            return name == null ? uuidText : name;
        } catch (IllegalArgumentException invalid) {
            return uuidText;
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        List<String> allowed = allowed(sender);
        List<String> result = new ArrayList<>();
        if (args.length == 1) {
            result.addAll(allowed);
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("toggle") && allowed.contains("toggle")
                || args[0].equalsIgnoreCase("mode") && allowed.contains("mode"))) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                result.add(player.getName());
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("mode") && allowed.contains("mode")) {
            result.addAll(List.of("menu", "teleportation", "rien", "suivant"));
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        result.removeIf(candidate -> !candidate.toLowerCase(Locale.ROOT).startsWith(typed));
        return result;
    }

    // --- EVENTS ---

    @EventHandler
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();

        // Mode « rien » (liste des joueurs désactivés) : on laisse le comportement vanilla
        Mode mode = modeOf(player);
        if (mode == Mode.RIEN) {
            return;
        }

        // Sinon, on applique la logique du plugin et on annule le swap vanilla
        event.setCancelled(true);
        FileConfiguration config = this.getConfig();

        for (String key : config.getConfigurationSection("actions").getKeys(false)) {
            if (checkConditions(player, config, key)) {
                boolean asOP = config.getBoolean("actions." + key + ".asOP");
                // menu rapide : les commandes « menu-commands » de l'action si elle en a, et seulement pour un client qui
                // sait afficher un dialogue ; sinon les commandes de téléportation
                boolean menu = mode == Mode.MENU && config.isList("actions." + key + ".menu-commands") && supportsDialogs(player);
                List<String> commands = config.getStringList("actions." + key + (menu ? ".menu-commands" : ".commands"));
                executeCommands(player, commands, asOP);
                if (!commands.isEmpty()) showHintOnce(player, menu);
                break;
            }
        }
    }

    private boolean checkConditions(Player player, FileConfiguration config, String key) {
        String permission = config.getString("actions." + key + ".permission", "none");
        List<String> worlds = config.getStringList("actions." + key + ".world");
        String regionName = config.getString("actions." + key + ".region", "none");
        boolean asOP = config.getBoolean("actions." + key + ".asOP");

        boolean hasPermission = permission.equals("none") || player.hasPermission(permission);

        // Gestion sécurisée si la liste des mondes est vide ou nulle
        boolean isInWorld = worlds.isEmpty() || worlds.contains("none") || worlds.contains(player.getWorld().getName());

        boolean isOpCheck = !asOP || player.isOp();
        boolean isInRegion = true;

        if (!regionName.equals("none")) {
            isInRegion = isPlayerInRegion(player, regionName);
        }

        return hasPermission && isInWorld && isOpCheck && isInRegion;
    }

    private boolean isPlayerInRegion(Player player, String regionName) {
        if (regionContainer == null) return false;

        RegionManager regionManager = regionContainer.get(BukkitAdapter.adapt(player.getWorld()));
        if (regionManager == null) return false;

        ProtectedRegion region = regionManager.getRegion(regionName);
        if (region == null) return false;

        return region.contains(player.getLocation().getBlockX(), player.getLocation().getBlockY(), player.getLocation().getBlockZ());
    }

    private void executeCommands(Player player, List<String> commands, boolean asOP) {
        commands.forEach(command -> {
            String cmd = command.replaceAll("%player%", player.getName());
            if (asOP) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            } else {
                player.chat("/" + cmd);
            }
        });
    }

    // --- CLASSE INTERNE POUR PLACEHOLDERAPI ---
    // Vous pouvez mettre ceci dans un fichier séparé si vous préférez, mais ça marche très bien ici.

    public class SHFKeyExpansion extends PlaceholderExpansion {
        private final SHFKey plugin;

        public SHFKeyExpansion(SHFKey plugin) {
            this.plugin = plugin;
        }

        @Override
        public @NotNull String getIdentifier() {
            return "shfkey";
        }

        @Override
        public @NotNull String getAuthor() {
            return "Cry";
        }

        @Override
        public @NotNull String getVersion() {
            return plugin.getPluginMeta().getVersion();
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public String onPlaceholderRequest(Player player, @NotNull String params) {
            if (player == null) return "";

            // Placeholder: %shfkey_is_enabled%
            if (params.equalsIgnoreCase("is_enabled")) {
                return plugin.isPluginEnabledFor(player) ? "true" : "false";
            }

            // Placeholder: %shfkey_mode% = menu, teleportation ou rien
            if (params.equalsIgnoreCase("mode")) {
                return plugin.modeOf(player).id;
            }

            return null;
        }
    }
}