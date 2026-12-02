/*
 * Copyright (c) 2018, Cameron <https://github.com/noremac201>
 * Copyright (c) 2018, Jacob M <https://github.com/jacoblairm>
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 *    list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND
 * ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.BaPB;

import com.google.inject.Provides;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.*;
import java.time.Instant;
import java.util.concurrent.ScheduledExecutorService;
import java.util.Map;
import java.util.HashMap;
import javax.inject.Inject;
import lombok.AccessLevel;
import lombok.Getter;
import net.runelite.api.*;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.chat.*;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ChatInput;
import net.runelite.client.game.WorldService;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Text;
import net.runelite.client.chat.ChatClient;
import net.runelite.http.api.worlds.World;
import net.runelite.http.api.worlds.WorldRegion;
import net.runelite.http.api.worlds.WorldResult;
import org.apache.commons.text.WordUtils;

import static net.runelite.client.RuneLite.RUNELITE_DIR;

@PluginDescriptor(
	name = "Barbarian Assault Personal Bests",
	description = "Emulates the normal plugin as well as saving personal bests",
	tags = {"minigame", "overlay", "timer", "Personal Bests","Time"}
)
@Slf4j
public class BaPBPlugin extends Plugin
{
	private static final int BA_WAVE_NUM_INDEX = 2;
	private static final int START_WAVE = 1;
    private static final int PREMOVE_Y_THRESHOLD = 5300;
	private static final String ENDGAME_REWARD_NEEDLE_TEXT = "<br>5";
	private volatile double currentpb; //This is to load overall pb
	private volatile double rolecurrentpb; //This is to load role specific pb's and gets set when the role is determined
	private static final String BA_COMMAND_STRING = "!ba";
	// Keep each BA time separate in RuneLite's generic chat value store.
	private static final String BA_CHAT_KEY_PREFIX = "ba:";
	private static final String RECENT_RUN_CONFIG_KEY = "recentRun";
	private static final String RECENT_RUN_CHAT_KEY = BA_CHAT_KEY_PREFIX + "recentRun";

	@Inject
	private Gson gson;

    // Constants for role-specific widget group IDs
    private static final int BA_ATTACKER_GROUP_ID = 485;
    private static final int BA_COLLECTOR_GROUP_ID = 486;
    private static final int BA_DEFENDER_GROUP_ID = 487;
    private static final int BA_HEALER_GROUP_ID = 488;

	private int gc;

	@Getter(AccessLevel.PACKAGE)
	private int inGameBit = 0;
    private int currentWave = 0;
    private Timers timers = new Timers();
    private volatile BaPBService.RoundSplits splitReference = BaPBService.RoundSplits.EMPTY;
    private BaPBConfig.WaveSplits splitMode = BaPBConfig.WaveSplits.OFF;
    private Lobby lobby = new Lobby();
	private String round_role;
	private Boolean scanning;
	private int round_roleID;
	private String roundFormat;
    private String roundStartedAt;
    private long roundStartedNanos;
    private final java.util.Set<Integer> observedQsWaves = new java.util.HashSet<>();
    private Map<String, String> currentTeam = new HashMap<>();
    private Boolean isLeader = false;
	//defines all of my specific widgets and icon names could I do it better yes, but like it works
	private Integer BaRoleWidget = 256;
	private Integer BaScrollWidget = 159;
	private Integer leaderID = 8;
	private Integer player1ID = 9;
	private Integer player2ID = 10;
	private Integer player3ID = 11;
	private Integer player4ID = 12;
	private Integer leadericonID = 18;
	private Integer player1iconID = 19;
	private Integer player2iconID = 20;
	private Integer player3iconID = 21;
	private Integer player4iconID = 22;
	private Integer attackerIcon = 20561;
	private Integer defenderIcon = 20566;
	private Integer collectorIcon = 20563;
	private Integer healerIcon = 20569;
    private Integer emptyIcon = -1;
	private PrintWriter out;
	private BufferedWriter bw;
	private FileWriter fw;



	@Inject
	private Client client;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private BaPBConfig config;

    @Inject
    private BaPBService service;

	@Inject
	private ConfigManager configManager;

	@Inject
	private ChatCommandManager chatCommandManager;

	@Inject
	private ChatClient chatClient;

	@Inject
	private ScheduledExecutorService executor;

    @Inject
    private WorldService worldService;

	@Provides
	BaPBConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(BaPBConfig.class);
	}


	StringBuilder str = new StringBuilder();
	@Override
	protected void startUp() throws Exception
	{
		File logFile = new File(RUNELITE_DIR, "barbarian-assault-pbs.csv");
		fw = new FileWriter(logFile, true);
		bw = new BufferedWriter(fw);
		out = new PrintWriter(bw);

		chatCommandManager.registerCommandAsync(BA_COMMAND_STRING, this::baLookup, this::baSubmit);
		scanning = false;
		str = new StringBuilder();
        currentTeam.clear();
        timers.resetAll();
		splitReference = BaPBService.RoundSplits.EMPTY;
	}

	@Override
	protected void shutDown() throws Exception
	{
		chatCommandManager.unregisterCommand(BA_COMMAND_STRING);
		scanning = false;
		shutDownActions();
		out.close();
		bw.close();
		fw.close();
		str = new StringBuilder();
        currentTeam.clear();
        timers.resetAll();
		splitReference = BaPBService.RoundSplits.EMPTY;
	}

	private void shutDownActions() throws IOException
	{
		out.flush();
		bw.flush();
		fw.flush();
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event) throws IOException//exception required to run .flush()
	{
		switch (event.getGroupId())
		{
			case InterfaceID.BARBASSAULT_WAVECOMPLETE:
			{
                Widget rewardWidget = client.getWidget(InterfaceID.BarbassaultWavecomplete.BARBASSAULT_COMPL_QUEENREWARDS);
                double roundSeconds = timers.getRoundSeconds(isLeader);
                if (rewardWidget != null && rewardWidget.getText().contains(ENDGAME_REWARD_NEEDLE_TEXT) && roundSeconds > 0)
				{
                    // Capture before logging, token fetching, or network work.
                	// Match the round timer's 2-tick scroller / 1-tick non-scroller correction.
                	Double elapsedRealTime = roundStartedAt == null ? null
                    : Math.max(0.0, (System.nanoTime() - roundStartedNanos) / 1_000_000_000.0
                        - (isLeader ? 2 : 1) * 0.6);
                	timers.stopAll();
                    reportWaveSplit(10);

					if ((roundSeconds < rolecurrentpb || rolecurrentpb == 0.0) && config.Seperate())
					{
						configManager.setRSProfileConfiguration("BaPB", round_role, roundSeconds);
						log.debug("Personal best of: {} saved in {}",roundSeconds, round_role);

                        chatMessageManager.queue(QueuedMessage.builder()
                            .type(ChatMessageType.CONSOLE)
							.runeLiteFormattedMessage("<col=00ff00>A new " + round_role + " PB has been achieved! " + formatRoundTime(rolecurrentpb) + " -> " + formatRoundTime(roundSeconds) + "</col>")
                            .build());
                        client.playSoundEffect(6765);
					}
					if ((roundSeconds < currentpb || currentpb == 0.0))
					{
						configManager.setRSProfileConfiguration("BaPB", "Barbarian Assault", roundSeconds);
						log.debug("Personal best of: {} saved in Barbarian Assault",roundSeconds);
					}
					configManager.setRSProfileConfiguration("BaPB", RECENT_RUN_CONFIG_KEY,
						gson.toJson(new RecentRun(roundSeconds, round_role)));
					if(config.Logging())
					{
						str
							.append(Instant.now().toString())
							.append(",")
							.append(String.valueOf(roundSeconds));
						out.println(str);
						str = new StringBuilder();
						shutDownActions();//this guarantees the new line is written to disk(prevents having to do weird jank turn plugin on/off behavior)
					}
					Map<String, String> teamSnapshot = new HashMap<>(currentTeam);
					Timers timersSnapshot = timers.copy();
					service.handleRoundEnd(teamSnapshot, roundFormat, timersSnapshot, isLeader, client.getLocalPlayer().getName(), getWorldRegion(), roundStartedAt, elapsedRealTime);
					roundStartedAt = null;
					roundFormat = null;
				}

				break;
			}
			case InterfaceID.BARBASSAULT_OVER_RECRUIT_PLAYER_NAMES: {
				currentTeam.clear();
				scanning = true;
				roundFormat = null;
			}
			case 159: {//this is to set scanning true when scroll is used on someone
				currentTeam.clear();
				scanning = true;
			}
			case 158: {//this is to set scanning true when scroll is used on someone
				currentTeam.clear();
				scanning = true;
			}
		}
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event){
		if (event.getGroupId() == BaRoleWidget) scanning = false;//sets scanning to false when leaving w1 or leaving for any reason
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
        WorldPoint wp = client.getLocalPlayer().getWorldLocation();

        int detectedWave = inWave();
        int detectedLobby = lobby.getLobbyId(wp);
        boolean goodPremove = isGoodPremove(wp);

        // Only scroller should calculate relative spawn point
        Lobby.RelativePoint relPoint = isLeader && config.SubmitQS() ? lobby.getRelativeCoordinates(wp, detectedLobby) : null;

        boolean enteredLobby = timers.lastWave > 0 && detectedWave == 0 && detectedLobby > 1;
        timers.updateState(detectedWave, detectedLobby, goodPremove, relPoint);

        // Capture the completed wave split before counting the next lobby's first QS tick.
        if (enteredLobby && timers.getWaveData().get(detectedLobby).getLobbyCount() == 1)
            reportWaveSplit(detectedLobby - 1);

        timers.onGameTick();

		if(scanning) {
			final String player;
			player = client.getLocalPlayer().getName();
			Widget leader = client.getWidget(BaRoleWidget,leaderID);
			Widget leaderIcon = client.getWidget(BaRoleWidget, leadericonID);
			Widget player1 = client.getWidget(BaRoleWidget,player1ID);
			Widget player1Icon = client.getWidget(BaRoleWidget,player1iconID);
			Widget player2 = client.getWidget(BaRoleWidget,player2ID);
			Widget player2Icon = client.getWidget(BaRoleWidget,player2iconID);
			Widget player3 = client.getWidget(BaRoleWidget,player3ID);
			Widget player3Icon = client.getWidget(BaRoleWidget,player3iconID);
			Widget player4 = client.getWidget(BaRoleWidget, player4ID);
			Widget player4Icon = client.getWidget(BaRoleWidget, player4iconID);
			log.debug("Scanning Team");

            // All players have a role assigned
			if (player1Icon.getModelId() != emptyIcon && player2Icon.getModelId() != emptyIcon && player3Icon.getModelId() != emptyIcon && player4Icon.getModelId() != emptyIcon && leaderIcon.getModelId() != emptyIcon){
				log.debug("Scanning Complete");
				log.debug("Leader is {}", leader.getText());
				log.debug("Player1 is {}", player1.getText());
				log.debug("Player2 is {}", player2.getText());
				log.debug("Player3 is {}", player3.getText());
				log.debug("Player4 is {}", player4.getText());


				if(str.length() == 0  && config.Logging()){
					log.debug("Created Log start");
					str
						.append(leader.getText())
						.append(",")
						.append(IDfinder(leaderIcon.getModelId()))
						.append(",")
						.append(player1.getText())
						.append(",")
						.append(IDfinder(player1Icon.getModelId()))
						.append(",")
						.append(player2.getText())
						.append(",")
						.append(IDfinder(player2Icon.getModelId()))
						.append(",")
						.append(player3.getText())
						.append(",")
						.append(IDfinder(player3Icon.getModelId()))
						.append(",")
						.append(player4.getText())
						.append(",")
						.append(IDfinder(player4Icon.getModelId()))
						.append(",");
				}
				scanning = false;


				for (int i = 8; i < 13; i++) {
					String player_in_list = (client.getWidget(BaRoleWidget, i).getText());
					String playerRole = IDfinder(client.getWidget(BaRoleWidget, (i+10)).getModelId());
					if (player.compareTo(player_in_list) == 0){
						//this checks which location the client is in the scroll
					round_roleID = client.getWidget(BaRoleWidget, (i+10)).getModelId();
					round_role = IDfinder(round_roleID);
					log.debug("Your role has been identified as {}",round_role);
					}
				}




				if((leaderIcon.getModelId() == attackerIcon)&&(player1Icon.getModelId() == collectorIcon)&&(player2Icon.getModelId() == healerIcon)&&(player4Icon.getModelId() == defenderIcon)){
					round_role = "Leech "+round_role;
					log.debug("This has been identified as a leech run as {}",round_role);
					roundFormat = "leech";
				} else if ((leaderIcon.getModelId() == attackerIcon)&&(player1Icon.getModelId() == attackerIcon)&&(player2Icon.getModelId() == healerIcon)&&(player3Icon.getModelId() == collectorIcon)&&(player4Icon.getModelId() == defenderIcon)) {
                    log.debug("This has been identified as a five man run as {}",round_role);
                    roundFormat = "five_man";
                } else if ((leaderIcon.getModelId() == attackerIcon)&&(player1Icon.getModelId() == healerIcon)&&(player2Icon.getModelId() == healerIcon)&&(player3Icon.getModelId() == collectorIcon)&&(player4Icon.getModelId() == defenderIcon)) {
                    round_role = "DH "+round_role;
                    log.debug("This has been identified as a duo heal run as {}",round_role);
                    roundFormat = "duo_heal";
                } else {
                    roundFormat = null;
                }


                if(player.equals(leader.getText())){
                    if (leaderIcon.getModelId() == attackerIcon && "five_man".equals(roundFormat)) {
                        round_role = "Main Attacker";
                        log.debug("You have been identified as Main Attacker");
                    }
                    isLeader = true;
				} else {
                    if (player.equals(player1.getText()) && "duo_heal".equals(roundFormat)) {
                        round_role = "DH 2nd Healer";
                        log.debug("You have been identified as 2nd Healer");
                    } else if (player.equals(player2.getText()) && "duo_heal".equals(roundFormat)) {
                        round_role = "DH Main Healer";
                        log.debug("You have been identified as Main Healer");
                    }
                    isLeader = false;
                }

                // Save team data for API call
                if(config.SubmitRuns())
                {
                    currentTeam.clear();

                    // Only save current team if leech / five_man / dh
                    if ("five_man".equals(roundFormat) || "leech".equals(roundFormat) || "duo_heal".equals(roundFormat)) {
                        switch(roundFormat) {
                            case "five_man":
                                currentTeam.put(leader.getText(), "Main Attacker");
                                currentTeam.put(player1.getText(), "2nd Attacker");
                                currentTeam.put(player2.getText(), IDfinder(player2Icon.getModelId()));
                                currentTeam.put(player3.getText(), IDfinder(player3Icon.getModelId()));
                                currentTeam.put(player4.getText(), IDfinder(player4Icon.getModelId()));
                                break;

                            case "leech":
                                currentTeam.put(leader.getText(), IDfinder(leaderIcon.getModelId()));
                                currentTeam.put(player1.getText(), IDfinder(player1Icon.getModelId()));
                                currentTeam.put(player2.getText(), IDfinder(player2Icon.getModelId()));
                                currentTeam.put(player4.getText(), IDfinder(player4Icon.getModelId()));
                                break;

                            case "duo_heal":
                                currentTeam.put(leader.getText(), IDfinder(leaderIcon.getModelId()));
                                currentTeam.put(player1.getText(), "2nd Healer");
                                currentTeam.put(player2.getText(), "Main Healer");
                                currentTeam.put(player3.getText(), IDfinder(player3Icon.getModelId()));
                                currentTeam.put(player4.getText(), IDfinder(player4Icon.getModelId()));
                                break;
                        }

                        log.debug("Current Team: {}", currentTeam);
                    } else {
                        log.debug("Not a valid leech or five man run");
                    }
                }

				if(config.Message())
				{
					chatMessageManager.queue(QueuedMessage.builder()
						.type(ChatMessageType.CONSOLE)
						.runeLiteFormattedMessage("Run identified as " + round_role + " good luck :)")
						.build());
				}
				//log.info(round_role);
				//log.info(String.valueOf(gameTime.getPBTime()));
			}
        }
    }

    private void loadPersonalBests(String role)
    {
        currentpb = 0.0;
        rolecurrentpb = 0.0;
        executor.execute(() -> {
            rolecurrentpb = getCurrentPB(role);
            currentpb = getCurrentPB("Barbarian Assault");
        });
    }

    private void loadWaveSplits(String player, String role)
    {
        splitReference = BaPBService.RoundSplits.EMPTY;
        splitMode = role != null && roundFormat != null ? config.waveSplits() : BaPBConfig.WaveSplits.OFF;
        final BaPBConfig.WaveSplits mode = splitMode;
        if (mode == BaPBConfig.WaveSplits.OFF || !service.supportsPersonalBest(role)) return;
        executor.execute(() -> {
            try
            {
                splitReference = service.fetchRound(player, role, mode == BaPBConfig.WaveSplits.WR);
            }
            catch (IOException ex) { log.warn("Unable to load wave splits", ex); }
        });
    }

    private void reportWaveSplit(int wave)
    {
        if (round_role == null || roundFormat == null
            || config.waveSplits() == BaPBConfig.WaveSplits.OFF || config.waveSplits() != splitMode) return;
        BaPBService.RoundSplits reference = splitReference;
        Double target = reference.cumulative.get(wave);
        Timers.WaveData data = timers.getWaveData().get(wave);
        if (target == null || data == null || data.getWaveAttemptCount() == 0) return;
        double elapsed = timers.getRoundTimer().getElapsedSeconds(isLeader, wave == 10);
        String message = "Wave " + wave + " Split: " + formatRoundTime(elapsed)
            + " (" + splitDifference(elapsed - target) + ")";
        chatMessageManager.queue(QueuedMessage.builder().type(ChatMessageType.CONSOLE)
            .runeLiteFormattedMessage(message).build());
    }

    private String splitDifference(double difference)
    {
        if (Math.abs(difference) < 0.05) difference = 0;
        return "<col=" + (difference > 0 ? "ff0000" : "00ff00") + ">"
            + String.format(java.util.Locale.ROOT, "%+.1fs", difference) + "</col>";
    }

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (event.getType() == ChatMessageType.GAMEMESSAGE
			&& event.getMessage().startsWith("---- Wave:"))
		{
			String[] message = event.getMessage().split(" ");
			currentWave = Integer.parseInt(message[BA_WAVE_NUM_INDEX]);

			if (currentWave == START_WAVE)
			{
                loadPersonalBests(round_role);
                loadWaveSplits(client.getLocalPlayer().getName(), round_role);

                timers.resetAll();
                timers.startRound();
                roundStartedNanos = System.nanoTime();
                roundStartedAt = Instant.now().toString();
                observedQsWaves.clear();
			}
            else if (observedQsWaves.add(currentWave))
            {
                // Mark the first observation even when submission is disabled,
                // so a reset can never submit a replacement QS.
                service.submitQsCheckpoint(new HashMap<>(currentTeam), roundFormat,
                    roundStartedAt, client.getLocalPlayer() == null ? null : client.getLocalPlayer().getName(),
                    currentWave, timers.getWaveData().get(currentWave), isLeader);
            }
		}

        // for some reason, the 'All of the Penance ... have been killed' are WELCOME messages for Healer/Collector/Defender roles
        if (event.getType() == ChatMessageType.WELCOME || event.getType() == ChatMessageType.GAMEMESSAGE
                && event.getMessage().startsWith("All of the Penance "))
        {
            checkNpcDeaths(event);
        }

        if (inWave() == 10 && event.getType() == ChatMessageType.GAMEMESSAGE
                && event.getMessage().equals("The Queen has arrived and you can no longer use the horn of glory!")) {
            double currentW10Time = timers.getWaveTimer(inWave()).getElapsedSeconds(isLeader, false);
            timers.setQueenSpawnTime(currentW10Time);
        }
	}

    private void checkNpcDeaths(ChatMessage chatMessage) {
        final MessageNode node = chatMessage.getMessageNode();
		String nodeValue = Text.removeTags(node.getValue()).replaceAll("@[a-z0-9_]{1,64}@", "");
        String[] parts = nodeValue.split(" ");

        if (parts.length < 5) {
            return;
        }

        final String npc = parts[4];
        // NOTE: This relies on the ba minigame plugin, maybe switch to own timers in the future
        String deathTimeStr = parts[parts.length - 1];

        // Remove trailing 's' if present
        if (deathTimeStr.endsWith("s")) {
            deathTimeStr = deathTimeStr.substring(0, deathTimeStr.length() - 1);
        }

        double deathTime;
        try {
            deathTime = Double.parseDouble(deathTimeStr);
        } catch (NumberFormatException e) {
            log.debug("Cant parse death time to double: {}", deathTimeStr);
            return; // if parsing fails, skip the switch
        }

        int wave_num = inWave();
        if (wave_num == 0) {
            log.debug("Can't set death times outside of wave");
            return;
        }

        switch (npc) {
            case "Rangers":
                timers.setRangerDeath(wave_num, deathTime);
                break;
            case "Fighters":
                timers.setFighterDeath(wave_num, deathTime);
                break;
            case "Runners":
                timers.setRunnerDeath(wave_num, deathTime);
                break;
            case "Healers":
                timers.setHealerDeath(wave_num, deathTime);
                break;
            default:
                break;
        }
    }

    private String getWorldRegion()
    {
        WorldResult worldResult = worldService.getWorlds();
        if (worldResult == null)
        {
            return null;
        }

        World world = worldResult.findWorld(client.getWorld());
        if (world == null)
        {
            return null;
        }

        WorldRegion region = world.getRegion();
        if (region == null)
        {
            return null;
        }

        String alpha2 = region.getAlpha2();

        // Only refine for US worlds
        if ("US".equals(alpha2))
        {
            EnumComposition locationEnum = client.getGameState().getState() >= GameState.LOGIN_SCREEN.getState()
                    ? client.getEnum(EnumID.WORLD_LOCATIONS)
                    : null;

            if (locationEnum != null)
            {
                int location = locationEnum.getIntValue(world.getId());
                if (location == -73)
                {
                    return "USW"; // US West
                }
                else if (location == -42)
                {
                    return "USE"; // US East
                }
            }
        }

        return alpha2;
    }

    private boolean isGoodPremove(WorldPoint wp)
    {
        return wp.getY() < PREMOVE_Y_THRESHOLD;
    }

    private int inWave()
    {
        // This method centralizes wave detection by combining multiple checks:
        // 1. Verifies inGameBit is 1 (player is in a BA game).
        // 2. Confirms the player is in an instanced region (BA is always instanced).
        // 3. Checks for a role-specific horn in the inventory.
        // 4. Ensures a role-specific widget is loaded (indicating the player has a role).
        // 5. Validates that currentWave is a valid number between 1 and 10.
        // Returns the wave number (1-10) if one condition is met; otherwise, returns 0.

        if ((inGameBit == 1 || hasRoleHorn() || hasRoleWidget()) && client.getTopLevelWorldView().isInstance()) {
            if (currentWave < 1 || currentWave > 10) {
                return 0;
            }
            return currentWave;
        }
        return 0;
    }

    private boolean hasRoleHorn()
    {
        ItemContainer inventory = client.getItemContainer(InventoryID.INVENTORY);
        if (inventory == null)
        {
            return false;
        }

        for (Item item : inventory.getItems())
        {
            if (item == null)
            {
                continue;
            }

            int id = item.getId();
            if (id == net.runelite.api.gameval.ItemID.BARBASSAULT_ATT_HORN_01 ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_ATT_HORN_02 ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_ATT_HORN_03 ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_ATT_HORN_04 ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_ATT_HORN_05 ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_DEFENDER_HORN ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_HORN_COLLECTOR ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_HEAL_HORN_01 ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_HEAL_HORN_02 ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_HEAL_HORN_03 ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_HEAL_HORN_04 ||
                    id == net.runelite.api.gameval.ItemID.BARBASSAULT_HEAL_HORN_05)
            {
                return true;
            }
        }
        return false;
    }

    private boolean hasRoleWidget()
    {
        return client.getWidget(BA_ATTACKER_GROUP_ID, 0) != null ||
                client.getWidget(BA_COLLECTOR_GROUP_ID, 0) != null ||
                client.getWidget(BA_DEFENDER_GROUP_ID, 0) != null ||
                client.getWidget(BA_HEALER_GROUP_ID, 0) != null;
    }

	private double getCurrentPB(String pbKey)
	{
		try
		{
			if (config.SyncPbs() && service.supportsPersonalBest(pbKey))
			{
				String playerName = client.getLocalPlayer().getName();
				return service.fetchPersonalBest(playerName, pbKey);
			}

			return configManager.getRSProfileConfiguration("BaPB", pbKey, double.class);
		}
		catch (Exception e)
		{
			log.warn("Unable to load current personal best for {}", pbKey, e);
			return 0.0;
		}
	}

	private String formatRoundTime(double time)
	{
		int totalSeconds = (int) Math.floor(time + 1e-9);
		int minutes = totalSeconds / 60;
		int seconds = totalSeconds % 60;
		int tenths = (int) Math.floor((time - totalSeconds) * 10.0 + 1e-9);

		return String.format("%d:%02d.%d", minutes, seconds, tenths);
	}

	void recentLookup(ChatMessage chatMessage){
		ChatMessageType type = chatMessage.getType();
		final String player;
		if (type.equals(ChatMessageType.PRIVATECHATOUT))
		{
			player = client.getLocalPlayer().getName();
		}
		else
		{
			player = Text.removeTags(chatMessage.getName())
				.replace('\u00A0', ' ');
		}
		final RecentRun recentRun;
		try
		{
			recentRun = chatClient.get(player, RECENT_RUN_CHAT_KEY, RecentRun.class);
		}
		catch (IOException | JsonParseException ex)
		{
			log.debug("unable to retrieve recent run", ex);
			return;
		}
		if (recentRun == null || !recentRun.isValid())
		{
			return;
		}
		String response = new ChatMessageBuilder()
			.append(ChatColorType.HIGHLIGHT)
			.append("Recent ")
			.append(ChatColorType.NORMAL)
			.append(recentRun.getRole())
			.append(" run: ")
			.append(ChatColorType.HIGHLIGHT)
			.append(formatRoundTime(recentRun.getTime()))
			.build();

		log.debug("Setting response {}", response);
		final MessageNode messageNode = chatMessage.getMessageNode();
		messageNode.setRuneLiteFormatMessage(response);
		client.refreshChat();
	}

	void baLookup(ChatMessage chatMessage, String message)
	{

		ChatMessageType type = chatMessage.getType();
		String search = message.substring(BA_COMMAND_STRING.length() + 1);
		final String player;
		if (type.equals(ChatMessageType.PRIVATECHATOUT))
		{
			player = client.getLocalPlayer().getName();
		}
		else
		{
			player = Text.removeTags(chatMessage.getName())
				.replace('\u00A0', ' ');
		}

		search = longBossName(search);

		if("Recent".equals(search)){
			recentLookup(chatMessage);
			return;
		}

		final double BaPb;
		try
		{
			BaPb = chatClient.get(player, BA_CHAT_KEY_PREFIX + search);
		}
		catch (IOException ex)
		{
			log.debug("unable to retrieve PB", ex);
			return;
		}
		int minutes = (int) (Math.floor(BaPb) / 60);
		double seconds = BaPb % 60;

		// If the seconds is an integer, it is ambiguous if the pb is a precise
		// pb or not. So we always show it without the trailing .00.
		final String time = Math.floor(seconds) == seconds ?
			String.format("%d:%02d.0", minutes, (int) seconds) :
			String.format("%d:%04.1f", minutes, seconds);

		String response = new ChatMessageBuilder()
			.append(ChatColorType.HIGHLIGHT)
			.append(search)
			.append(ChatColorType.NORMAL)
			.append(" personal best: ")
			.append(ChatColorType.HIGHLIGHT)
			.append(time)
			.build();

		log.debug("Setting response {}", response);
		final MessageNode messageNode = chatMessage.getMessageNode();
		messageNode.setRuneLiteFormatMessage(response);
		client.refreshChat();
	}
	private boolean baSubmit(ChatInput chatInput, String value)
	{
		int idx = value.indexOf(' ');
		final String boss = longBossName(value.substring(idx + 1));
		if ("Recent".equals(boss))
		{
			return recentSubmit(chatInput);
		}
		final boolean syncPbs = config.SyncPbs() && service.supportsPersonalBest(boss);
		final double profilePb = syncPbs ? 0.0 :
			configManager.getRSProfileConfiguration("BaPB", boss, double.class);

		if (!syncPbs && profilePb <= 0)
		{
			return false;
		}

		final String playerName = client.getLocalPlayer().getName();

		executor.execute(() ->
		{
			try
			{
				final double pb = syncPbs ? service.fetchPersonalBest(playerName, boss) : profilePb;
				if (pb <= 0)
				{
					return;
				}

				chatClient.submit(playerName, BA_CHAT_KEY_PREFIX + boss, pb);
			}
			catch (Exception ex)
			{
				log.warn("unable to submit personal best", ex);
			}
			finally
			{
				chatInput.resume();
			}
		});

		return true;
	}

	private boolean recentSubmit(ChatInput chatInput)
	{
		final RecentRun recentRun;
		try
		{
			String json = configManager.getRSProfileConfiguration("BaPB", RECENT_RUN_CONFIG_KEY, String.class);
			recentRun = gson.fromJson(json, RecentRun.class);
		}
		catch (JsonParseException ex)
		{
			log.warn("unable to load recent run", ex);
			return false;
		}
		if (recentRun == null || !recentRun.isValid())
		{
			return false;
		}

		final String playerName = client.getLocalPlayer().getName();
		executor.execute(() ->
		{
			try
			{
				chatClient.submit(playerName, RECENT_RUN_CHAT_KEY, recentRun);
			}
			catch (IOException ex)
			{
				log.warn("unable to submit recent run", ex);
			}
			finally
			{
				chatInput.resume();
			}
		});
		return true;
	}

	private String IDfinder(int roleID){
		if (roleID == attackerIcon) return "Attacker";
		if (roleID == defenderIcon) return "Defender";
		if (roleID == collectorIcon) return "Collector";
		if (roleID == healerIcon) return "Healer";
		return "";
	}

	private static String longBossName(String boss)
	{
		switch (boss.toLowerCase())
		{
			case "att":
			case "a":
			case "main":
				return "Main Attacker";

			case "2a":
				return "Attacker";

			case "la":
				return "Leech Attacker";

            case "dha":
                return "DH Attacker";

			case "heal":
			case "h":
				return "Healer";

			case "lh":
				return "Leech Healer";

            case "dh2":
            case "2h":
			case "dh2h":
                return "DH 2nd Healer";

            case "dhh":
            case "dh":
            case "mh":
                return "DH Main Healer";

			case "def":
			case "d":
				return "Defender";

			case "ld":
				return "Leech Defender";

            case "dhd":
                return "DH Defender";

			case "eggboi":
			case "coll":
			case "col":
			case "c":
				return "Collector";

			case "lc":
				return "Leech Collector";

            case "dhc":
                return "DH Collector";

			case "":
			case " ":
			case "ba":
				return "Barbarian Assault";

			case "r":
				return "Recent";

			case "gc":
				return "Gc";

			default:
				return WordUtils.capitalize(boss);
		}
	}
}
