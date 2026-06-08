package com.microsoft.docs.iothub.samples;

import com.microsoft.azure.sdk.iot.device.DeviceClient;
import com.microsoft.azure.sdk.iot.device.IotHubClientProtocol;
import com.microsoft.azure.sdk.iot.device.Message;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DPSGroupSample {

    // Change the following consts to connect to the DPS
    private static final String PRIMARY_KEY = "1Ly0jyg8HG8OKygnYYji9KSp4chqIiWd7k9lyRaeYQKnErTKrMPnGCwXTLVUden8YFfAOv8ccw7AAIoT0rH3Dg==";
    private static final String ID_SCOPE = "0ne0120C347";

    // The following consts should not be changed
    private static final String DESIRED_DEVICE_ID = "mytestdevice";
    private static final String GLOBAL_ENDPOINT = "global.azure-devices-provisioning.net";
    private static final String API_VERSION = "2021-06-01";

    public void runSample() throws Exception {
        System.out.println("Initializing the device provisioning client...");

        String derivedKey = computeDerivedSymmetricKey(Base64.getDecoder().decode(PRIMARY_KEY), DESIRED_DEVICE_ID);
        System.out.println("Derived key: " + derivedKey);

        // Generate SAS token
        String resourceUri = ID_SCOPE + "/registrations/" + DESIRED_DEVICE_ID;
        String sasToken = generateSasToken(resourceUri, derivedKey, 3600);

        System.out.println("Registering with the device provisioning service...");

        HttpClient httpClient = HttpClient.newHttpClient();

        // Step 1: PUT to register
        String registerUrl = "https://" + GLOBAL_ENDPOINT + "/" + ID_SCOPE
                + "/registrations/" + DESIRED_DEVICE_ID + "/register?api-version=" + API_VERSION;

        HttpRequest registerRequest = HttpRequest.newBuilder()
                .uri(URI.create(registerUrl))
                .header("Content-Type", "application/json")
                .header("Authorization", sasToken)
                .PUT(HttpRequest.BodyPublishers.ofString("{\"registrationId\":\"" + DESIRED_DEVICE_ID + "\"}"))
                .build();

        HttpResponse<String> registerResponse = httpClient.send(registerRequest, HttpResponse.BodyHandlers.ofString());

        if (registerResponse.statusCode() != 202) {
            System.out.println("Registration failed with status " + registerResponse.statusCode()
                    + ": " + registerResponse.body());
            return;
        }

        // Step 2: Poll for completion
        String operationId = extractJsonValue(registerResponse.body(), "operationId");
        String status = extractJsonValue(registerResponse.body(), "status");

        String statusUrl = "https://" + GLOBAL_ENDPOINT + "/" + ID_SCOPE
                + "/registrations/" + DESIRED_DEVICE_ID + "/operations/" + operationId
                + "?api-version=" + API_VERSION;

        while ("assigning".equals(status)) {
            Thread.sleep(3000);
            HttpRequest statusRequest = HttpRequest.newBuilder()
                    .uri(URI.create(statusUrl))
                    .header("Authorization", sasToken)
                    .GET()
                    .build();

            HttpResponse<String> statusResponse = httpClient.send(statusRequest, HttpResponse.BodyHandlers.ofString());
            status = extractJsonValue(statusResponse.body(), "status");

            if ("assigned".equals(status)) {
                String assignedHub = extractJsonValue(statusResponse.body(), "assignedHub");
                String deviceId = extractJsonValue(statusResponse.body(), "deviceId");

                System.out.println("Device " + deviceId + " registered to " + assignedHub + ".");

                System.out.println("Creating symmetric key authentication for IoT Hub...");
                String connectionString = "HostName=" + assignedHub
                        + ";DeviceId=" + deviceId
                        + ";SharedAccessKey=" + derivedKey;
                System.out.println("[DEBUG] Connection string: " + connectionString);

                System.out.println("Testing the provisioned device with IoT Hub...");
                // Allow time for provisioning to propagate to IoT Hub
                DeviceClient iotClient = new DeviceClient(connectionString, IotHubClientProtocol.MQTT);
                int maxRetries = 3;
                for (int attempt = 1; attempt <= maxRetries; attempt++) {
                    try {
                        Thread.sleep(5000);
                        System.out.println("Connecting to IoT Hub (attempt " + attempt + "/" + maxRetries + ")...");
                        iotClient.open(false);
                        break;
                    } catch (Exception ex) {
                        if (attempt == maxRetries) throw ex;
                        System.out.println("Connection failed, retrying...");
                    }
                }

                System.out.println("Sending a telemetry message...");
                Message message = new Message("TestMessage".getBytes(StandardCharsets.UTF_8));
                iotClient.sendEventAsync(message, (sentMessage, e, ctx) -> {}, null);

                Thread.sleep(2000);
                iotClient.close();
            } else if (!"assigning".equals(status)) {
                System.out.println("Registration failed. Status: " + status);
                System.out.println("Response: " + statusResponse.body());
            }
        }

        System.out.println("Finished.");
    }

    private static String computeDerivedSymmetricKey(byte[] masterKey, String registrationId) throws Exception {
        Mac hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(masterKey, "HmacSHA256"));
        return Base64.getEncoder().encodeToString(hmac.doFinal(registrationId.getBytes(StandardCharsets.UTF_8)));
    }

    private static String generateSasToken(String resourceUri, String keyBase64, long expirySeconds) throws Exception {
        String encodedUri = URLEncoder.encode(resourceUri, StandardCharsets.UTF_8);
        long expiry = (System.currentTimeMillis() / 1000) + expirySeconds;
        String toSign = encodedUri + "\n" + expiry;

        byte[] keyBytes = Base64.getDecoder().decode(keyBase64);
        Mac hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
        String signature = Base64.getEncoder().encodeToString(hmac.doFinal(toSign.getBytes(StandardCharsets.UTF_8)));

        return "SharedAccessSignature sr=" + encodedUri
                + "&sig=" + URLEncoder.encode(signature, StandardCharsets.UTF_8)
                + "&se=" + expiry
                + "&skn=registration";
    }

    private static String extractJsonValue(String json, String key) {
        Pattern pattern = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]+)\"");
        Matcher matcher = pattern.matcher(json);
        return matcher.find() ? matcher.group(1) : null;
    }

    static void main() {
        try {
            new DPSGroupSample().runSample();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

/*
using Microsoft.Azure.Devices.Client;
using Microsoft.Azure.Devices.Provisioning.Client;
using Microsoft.Azure.Devices.Provisioning.Client.Transport;
using Microsoft.Azure.Devices.Shared;
using System;
using System.Security.Cryptography;
using System.Text;
using System.Threading.Tasks;

namespace AzCourse.DPS.Sample
{
    internal class DPSGroupSample
    {
        // Change the following consts to connect to the DPS
        const string PRIMARY_KEY = @"{PASTE HERE THE GROUP PRIMARY KEY}";
        const string ID_SCOPE = "{PASTE HERE THE ID SCOPE OF THE DPS";

        // The following consts should not be changed
        const string DESIRED_DEVICE_ID = "dev-group-1";
        const string GLOBAL_ENDPOINT = "global.azure-devices-provisioning.net";

        public async Task RunSampleAsync()
        {
            Console.WriteLine($"Initializing the device provisioning client...");

            var derivedKey=ComputeDerivedSymmetricKey(Convert.FromBase64String(PRIMARY_KEY), DESIRED_DEVICE_ID);

            using var security = new SecurityProviderSymmetricKey(
                DESIRED_DEVICE_ID,
                derivedKey,
                null);

            using var transportHandler = GetTransportHandler();

            ProvisioningDeviceClient provClient = ProvisioningDeviceClient.Create(
                GLOBAL_ENDPOINT,
                ID_SCOPE,
                security,
                transportHandler);

            Console.WriteLine($"Initialized for device Id {security.GetRegistrationID()}.");

            Console.WriteLine("Registering with the device provisioning service...");
            try
            {
                DeviceRegistrationResult result = await provClient.RegisterAsync();

                if (result.Status != ProvisioningRegistrationStatusType.Assigned)
                {
                    Console.WriteLine($"Registration failed. Error: " + result.ErrorMessage);
                    return;
                }

                Console.WriteLine($"Device {result.DeviceId} registered to {result.AssignedHub}.");

                Console.WriteLine("Creating symmetric key authentication for IoT Hub...");
                IAuthenticationMethod auth = new DeviceAuthenticationWithRegistrySymmetricKey(
                    result.DeviceId,
                    security.GetPrimaryKey());

                Console.WriteLine($"Testing the provisioned device with IoT Hub...");
                using DeviceClient iotClient = DeviceClient.Create(result.AssignedHub, auth, TransportType.Mqtt);

                Console.WriteLine("Sending a telemetry message...");
                using var message = new Message(Encoding.UTF8.GetBytes("TestMessage"));
                await iotClient.SendEventAsync(message);
            }
            catch (Exception ex)
            {
                Console.WriteLine(ex.Message);
            }

            Console.WriteLine("Finished.");
        }

        private ProvisioningTransportHandler GetTransportHandler()
        {
            return new ProvisioningTransportHandlerHttp();
        }

        private string ComputeDerivedSymmetricKey(byte[] masterKey, string registrationId)
        {
            using (var hmac = new HMACSHA256(masterKey))
            {
                return Convert.ToBase64String(hmac.ComputeHash(Encoding.UTF8.GetBytes(registrationId)));
            }
        }
    }
}

 */
