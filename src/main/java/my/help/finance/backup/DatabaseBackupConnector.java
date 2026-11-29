package my.help.finance.backup;

import org.apache.catalina.connector.Connector;
import org.apache.coyote.http11.Http11NioProtocol;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;

@Component
class DatabaseBackupConnector implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {
    private final Connector connector;

    DatabaseBackupConnector(@Value("${backup.port}") int port, @Value("${backup.address}") String address)
            throws UnknownHostException {
        connector = new Connector(Http11NioProtocol.class.getName());
        connector.setPort(port);
        ((Http11NioProtocol) connector.getProtocolHandler()).setAddress(InetAddress.getByName(address));
    }

    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        factory.addAdditionalConnectors(connector);
    }

    int localPort() {
        return connector.getLocalPort();
    }
}
