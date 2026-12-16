package com.seii.legal.function.support;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * AI 供应商 Base URL 安全策略：
 * <ul>
 *   <li>仅 localhost（字面主机名）允许使用 http，其余主机必须 https；</li>
 *   <li>解析目标主机，拒绝私网、回环、链路本地、云元数据、保留地址等非公网地址；</li>
 *   <li>禁止 URL 内嵌账号密码、查询参数与片段。</li>
 * </ul>
 */
@Component
public class ProviderUrlPolicy {
    public static final int MAX_URL_LENGTH = 512;

    @FunctionalInterface
    public interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private final HostResolver resolver;

    public ProviderUrlPolicy() {
        this(InetAddress::getAllByName);
    }

    public ProviderUrlPolicy(HostResolver resolver) {
        this.resolver = resolver;
    }

    /** 校验通过返回 null，否则返回可直接展示给用户的中文错误信息。 */
    public String validate(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "请填写合法的 Base URL";
        }
        String url = rawUrl.trim();
        if (url.length() > MAX_URL_LENGTH) {
            return "Base URL 长度不能超过 " + MAX_URL_LENGTH + " 个字符";
        }
        if (url.chars().anyMatch(Character::isWhitespace)) {
            return "Base URL 不能包含空白字符";
        }
        URI uri;
        try {
            uri = new URI(url);
        } catch (Exception exception) {
            return "请填写合法的 Base URL";
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return "Base URL 仅支持 HTTP/HTTPS 协议";
        }
        if (uri.getRawUserInfo() != null) {
            return "Base URL 不能包含用户名或密码";
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            return "Base URL 不能包含查询参数或片段";
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return "请填写合法的 Base URL";
        }
        host = normalizeHost(host);
        boolean localhost = "localhost".equalsIgnoreCase(host);
        if ("http".equals(scheme) && !localhost) {
            return "除 localhost 外，Base URL 必须使用 HTTPS";
        }
        if (localhost) {
            return null;
        }
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (Exception exception) {
            return "Base URL 主机无法解析，请检查地址";
        }
        if (addresses == null || addresses.length == 0) {
            return "Base URL 主机无法解析，请检查地址";
        }
        for (InetAddress address : addresses) {
            if (address == null || isBlockedAddress(address)) {
                return "Base URL 不允许指向本机、内网、链路本地或云元数据等非公网地址";
            }
        }
        return null;
    }

    private static String normalizeHost(String host) {
        String value = host.trim();
        if (value.startsWith("[") && value.endsWith("]") && value.length() > 2) {
            value = value.substring(1, value.length() - 1);
        }
        while (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    public static boolean isBlockedAddress(InetAddress address) {
        if (address == null) {
            return true;
        }
        byte[] raw = address.getAddress();
        if (address instanceof Inet6Address) {
            byte[] mapped = ipv4Mapped(raw);
            if (mapped != null) {
                return isBlockedIpv4(mapped);
            }
            if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                    || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                    || address.isMulticastAddress()) {
                return true;
            }
            int first = raw[0] & 0xFF;
            // fc00::/7 唯一本地地址（IPv6 ULA）
            return (first & 0xFE) == 0xFC;
        }
        if (address instanceof Inet4Address) {
            return isBlockedIpv4(raw);
        }
        return address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress();
    }

    private static byte[] ipv4Mapped(byte[] raw) {
        if (raw == null || raw.length != 16) {
            return null;
        }
        for (int i = 0; i < 10; i++) {
            if (raw[i] != 0) {
                return null;
            }
        }
        if ((raw[10] & 0xFF) != 0xFF || (raw[11] & 0xFF) != 0xFF) {
            return null;
        }
        byte[] mapped = new byte[4];
        System.arraycopy(raw, 12, mapped, 0, 4);
        return mapped;
    }

    private static boolean isBlockedIpv4(byte[] raw) {
        if (raw == null || raw.length != 4) {
            return true;
        }
        int b0 = raw[0] & 0xFF;
        int b1 = raw[1] & 0xFF;
        int b2 = raw[2] & 0xFF;
        // 0.0.0.0/8 本网络
        if (b0 == 0) return true;
        // 10.0.0.0/8 私网
        if (b0 == 10) return true;
        // 100.64.0.0/10 运营商级 NAT（含部分云元数据 100.100.100.200）
        if (b0 == 100 && b1 >= 64 && b1 <= 127) return true;
        // 127.0.0.0/8 回环
        if (b0 == 127) return true;
        // 169.254.0.0/16 链路本地（含 169.254.169.254 云元数据）
        if (b0 == 169 && b1 == 254) return true;
        // 172.16.0.0/12 私网
        if (b0 == 172 && b1 >= 16 && b1 <= 31) return true;
        // 192.0.0.0/24 IETF 协议分配（含 Oracle 云元数据 192.0.0.192）
        if (b0 == 192 && b1 == 0 && b2 == 0) return true;
        // 192.168.0.0/16 私网
        if (b0 == 192 && b1 == 168) return true;
        // 198.18.0.0/15 基准测试网络
        if (b0 == 198 && (b1 == 18 || b1 == 19)) return true;
        // 198.51.100.0/24、203.0.113.0/24 文档保留
        if (b0 == 198 && b1 == 51 && b2 == 100) return true;
        if (b0 == 203 && b1 == 0 && b2 == 113) return true;
        // 224.0.0.0/4 组播与 240.0.0.0/4 保留
        return b0 >= 224;
    }
}
