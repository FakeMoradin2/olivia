module com.chong.expedientes {
    requires javafx.controls;
    requires javafx.fxml;

    opens com.chong.expedientes to javafx.fxml;
    exports com.chong.expedientes;
    exports com.chong.expedientes.exception;
    exports com.chong.expedientes.infrastructure.pdf;
    exports com.chong.expedientes.infrastructure.pdf.filysystem;
}
