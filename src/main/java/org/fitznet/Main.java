package org.fitznet;

import lombok.extern.slf4j.Slf4j;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.OnlineStatus;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import org.fitznet.listener.LoginListener;
import org.fitznet.listener.SlashCommandListener;
import org.fitznet.service.PrivateRoomService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@Slf4j
@SpringBootApplication
public class Main {

    @Value("${discord.bot.token}")
    private String botToken;

    public static void main(String[] args) {
        SpringApplication.run(Main.class, args);
    }

    @Bean
    public PrivateRoomService privateRoomService() {
        return new PrivateRoomService();
    }

    @Bean
    public JDA discordBotClient(PrivateRoomService privateRoomService) throws InterruptedException {
        JDA jda = JDABuilder.createDefault(botToken)
                .setStatus(OnlineStatus.ONLINE)
                .setActivity(Activity.watching("The server... at all times"))
                .build().awaitReady();

        // Add event listeners
        jda.addEventListener(new LoginListener(jda));
        jda.addEventListener(new SlashCommandListener(privateRoomService));
        jda.addEventListener(privateRoomService); // For voice channel cleanup

        // Register slash commands
        registerSlashCommands(jda);

        log.info("Discord bot initialized successfully with slash commands");
        return jda;
    }

    /**
     * Registers slash commands with Discord
     */
    private void registerSlashCommands(JDA jda) {
        jda.updateCommands().addCommands(
            Commands.slash("room", "Create a private voice channel with another user")
                .addOption(OptionType.USER, "user", "The user to invite to the private room", true)
        ).queue(
            success -> log.info("Successfully registered {} slash commands", success.size()),
            error -> log.error("Failed to register slash commands", error)
        );
    }

    @Bean
    public BotController botController(JDA jda, @Value("${discord.bot.token}") String token) {
        return new BotController(jda, token);
    }
}