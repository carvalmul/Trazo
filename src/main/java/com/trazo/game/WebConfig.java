package com.trazo.game;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.context.annotation.Bean;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;
@Configuration
@EnableWebSocket
public class WebConfig implements WebSocketConfigurer {
    private final GameServer game;
    private final String origin;
    public WebConfig(GameServer game, @Value("${trazo.allowed-origin:}") String origin){this.game=game;this.origin=origin;}
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry){
        var registration=registry.addHandler(game,"/ws");
        if(!origin.isBlank()) registration.setAllowedOrigins(origin);
    }
    @Bean public ServletServerContainerFactoryBean webSocketContainer(){
        var bean=new ServletServerContainerFactoryBean();
        bean.setMaxTextMessageBufferSize(65536);
        bean.setMaxSessionIdleTimeout(3600000L);
        return bean;
    }
}
