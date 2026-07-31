module com.chong.expedientes {
    requires java.desktop;
    requires java.net.http;
    requires java.sql;
    requires javafx.controls;
    requires javafx.fxml;
    requires org.apache.pdfbox;
    requires org.xerial.sqlitejdbc;

    opens com.chong.expedientes to javafx.fxml;
    opens com.chong.expedientes.ui.controller to javafx.fxml;

    exports com.chong.expedientes;
    exports com.chong.expedientes.domain.model;
    exports com.chong.expedientes.exception;
    exports com.chong.expedientes.application;
    exports com.chong.expedientes.application.search;
    exports com.chong.expedientes.application.detection;
    exports com.chong.expedientes.application.organize;
    exports com.chong.expedientes.infrastructure.pdf;
    exports com.chong.expedientes.infrastructure.pdf.filysystem;
    exports com.chong.expedientes.infrastructure.ocr;
    exports com.chong.expedientes.infrastructure.ai;
    exports com.chong.expedientes.infrastructure.persistence;
    exports com.chong.expedientes.ui;
    exports com.chong.expedientes.ui.controller;
    exports com.chong.expedientes.util;
    exports com.chong.expedientes.config;
}
