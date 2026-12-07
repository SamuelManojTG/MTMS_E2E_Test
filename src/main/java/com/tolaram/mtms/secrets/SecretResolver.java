package com.tolaram.mtms.secrets;

/** Resolves a named secret from an external store. Implementations must never log the value. */
public interface SecretResolver {

    /** @return the secret value, never null; throws FrameworkException when it cannot be resolved */
    String resolve(String name);
}
