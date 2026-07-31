package com.chong.expedientes;

import com.chong.expedientes.application.DocumentLibrary;
import com.chong.expedientes.infrastructure.ai.OllamaClient;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;

public class HelloApplication extends Application {

    @Override
    public void start(Stage stage) throws IOException {
        FXMLLoader loader = new FXMLLoader(
                HelloApplication.class.getResource("/fxml/main-shell.fxml")
        );
        Scene scene = new Scene(loader.load(), 1100, 720);
        scene.getStylesheets().add(
                HelloApplication.class.getResource("/css/app.css").toExternalForm()
        );
        stage.setTitle("Oliv.ia");
        stage.setMinWidth(900);
        stage.setMinHeight(600);
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        OllamaClient.shared().shutdown();
        DocumentLibrary.getInstance().closePersistence();
    }
}
