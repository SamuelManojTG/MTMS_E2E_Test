package com.tolaram.mtms.secrets;

import com.tolaram.mtms.exceptions.FrameworkException;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.GetParameterRequest;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads SecureString (or plain) parameters from AWS Systems Manager Parameter Store using the default
 * AWS credential/region chain. Results are cached per parameter name for the JVM lifetime; the SSM
 * client is only created on first use, so projects that never configure *.ssm.parameter pay nothing.
 */
public class ParameterStoreSecretResolver implements SecretResolver {

    private final Map<String, String> cache = new ConcurrentHashMap<>();
    private volatile SsmClient client;

    @Override
    public String resolve(String parameterName) {
        if (parameterName == null || parameterName.isBlank()) {
            throw new FrameworkException("SSM parameter name must not be blank");
        }
        return cache.computeIfAbsent(parameterName, this::fetch);
    }

    private String fetch(String parameterName) {
        try {
            String value = client().getParameter(GetParameterRequest.builder()
                    .name(parameterName)
                    .withDecryption(true)
                    .build()).parameter().value();
            if (value == null || value.isEmpty()) {
                throw new FrameworkException("SSM parameter '" + parameterName + "' is empty");
            }
            return value;
        } catch (FrameworkException e) {
            throw e;
        } catch (Exception e) {
            // Only the parameter NAME is reported - never the value.
            throw new FrameworkException("Could not read SSM parameter '" + parameterName + "': "
                    + e.getClass().getSimpleName(), e);
        }
    }

    private SsmClient client() {
        SsmClient local = client;
        if (local == null) {
            synchronized (this) {
                if (client == null) {
                    client = SsmClient.create();
                }
                local = client;
            }
        }
        return local;
    }
}
