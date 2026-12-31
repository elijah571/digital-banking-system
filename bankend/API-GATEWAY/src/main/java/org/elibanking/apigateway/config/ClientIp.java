package org.elibanking.apigateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;

/**
 * The internet address of the visitor. Behind a web server, every request comes from the address of that server. Then all visitors would
 * share one limit, and one of them could use it up for everybody. So the web server's {@code X-Forwarded-For} is used, but only when
 * {@code TRUST_FORWARDED_FOR} says that such a server is there. Otherwise anybody could write any address into that header.
 */
@Component
public class ClientIp {

    public static final String HEADER = "X-Client-Ip";
    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private final boolean behindWebServer;

    public ClientIp(@Value("${gateway.trust-forwarded-for:false}") boolean behindWebServer) {
        this.behindWebServer = behindWebServer;
    }

    public String of(ServerHttpRequest request) {
        if (behindWebServer) {
            String forwarded = String.join(",", request.getHeaders().getValuesAsList(FORWARDED_FOR));
            // The last one. Our web server wrote it, and what stands before it can come from the visitor.
            String last = forwarded.substring(forwarded.lastIndexOf(',') + 1).trim();
            try {
                return network(InetAddress.ofLiteral(last));   // never asks DNS
            } catch (IllegalArgumentException notAnAddress) {
                // the connection below
            }
        }
        InetSocketAddress address = request.getRemoteAddress();
        return address == null || address.getAddress() == null ? "unknown" : network(address.getAddress());
    }

    /** One IPv6 customer has at least 2^64 addresses, so the first half counts as one visitor. */
    private static String network(InetAddress address) {
        if (!(address instanceof Inet6Address)) return address.getHostAddress();
        byte[] bytes = address.getAddress();
        StringBuilder half = new StringBuilder();
        for (int i = 0; i < 8; i += 2) half.append("%x:".formatted((bytes[i] & 0xff) << 8 | bytes[i + 1] & 0xff));
        return half.append(":").toString();
    }
}
