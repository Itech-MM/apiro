package io.github.itech_mm.apiro.mcp.license;

public interface TokenVerifier {

    VerifiedToken verify(String token) throws TokenException;
}
