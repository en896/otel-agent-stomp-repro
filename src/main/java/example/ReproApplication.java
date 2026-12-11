package example;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.InterceptableChannel;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@SpringBootApplication
public class ReproApplication {

    private static final Logger log = LoggerFactory.getLogger(ReproApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(ReproApplication.class, args);
    }

    @Configuration
    @EnableWebSocketMessageBroker
    static class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

        @Override
        public void registerStompEndpoints(StompEndpointRegistry registry) {
            registry.addEndpoint("/ws");
        }

        @Override
        public void configureMessageBroker(MessageBrokerRegistry registry) {
            ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
            scheduler.initialize();
            registry.enableSimpleBroker("/topic")
                    .setHeartbeatValue(new long[] {10000, 10000})
                    .setTaskScheduler(scheduler);
        }

        @Override
        public void configureClientInboundChannel(ChannelRegistration registration) {
            registration.interceptors(new AppInterceptor());
        }
    }

    // Diagnostics only: shows whether an application interceptor still sees the StompHeaderAccessor.
    static class AppInterceptor implements ChannelInterceptor {

        @Override
        public Message<?> preSend(Message<?> message, MessageChannel channel) {
            boolean found = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class) != null;
            log.info("app interceptor: {} StompHeaderAccessor={}",
                    message.getHeaders().get("simpMessageType"), found ? "found" : "MISSING");
            return message;
        }
    }

    // Diagnostics only: logs the interceptors of every channel at startup.
    @Bean
    ApplicationRunner logChannelInterceptors(Map<String, InterceptableChannel> channels) {
        return args -> channels.forEach((name, channel) -> log.info("channel {} interceptors {}", name,
                channel.getInterceptors().stream().map(i -> i.getClass().getSimpleName()).toList()));
    }
}
