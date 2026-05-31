// Copyright (c) Microsoft. All rights reserved.
// Licensed under the MIT license. See LICENSE file in the project root for full license information.

// This application uses the Azure IoT Hub device SDK for Java
// For samples see: https://github.com/Azure/azure-iot-sdk-java/tree/master/device/iot-device-samples

package com.microsoft.docs.iothub.samples;

import com.microsoft.azure.sdk.iot.device.*;
import com.microsoft.azure.sdk.iot.device.exceptions.IotHubClientException;
import com.google.gson.Gson;

import java.io.*;
import java.net.URISyntaxException;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public class SimulatedDevice {
  // The device connection string to authenticate the device with your IoT hub.
  private static String connString = System.getenv("CONN_STRING");

  // Using the MQTT protocol to connect to IoT Hub
  private static IotHubClientProtocol protocol = IotHubClientProtocol.MQTT;
  private static DeviceClient client;

  // Specify the telemetry to send to your IoT hub.
  private static class TelemetryDataPoint {
    public double temperature;
    public double humidity;
    public String status;

    // Serialize object to JSON format.
    public String serialize() {
      Gson gson = new Gson();
      return gson.toJson(this);
    }
  }

  // Callback to handle incoming cloud-to-device (C2D) messages from IoT Hub.
  private static class CloudToDeviceMessageCallback implements MessageCallback {
    @Override
    public IotHubMessageResult onCloudToDeviceMessageReceived(Message msg, Object context) {
      System.out.println("Received cloud-to-device message:");
      System.out.println("  Message ID  : " + msg.getMessageId());
      System.out.println("  Correlation : " + msg.getCorrelationId());
      System.out.println("  Content     : " + new String(msg.getBytes(), Message.DEFAULT_IOTHUB_MESSAGE_CHARSET));

      // Print any custom properties attached to the message.
      for (MessageProperty property : msg.getProperties()) {
        System.out.println("  Property    : " + property.getName() + " = " + property.getValue());
      }

      // Acknowledge the message so IoT Hub removes it from the queue.
      return IotHubMessageResult.COMPLETE;
    }
  }

  // Print the acknowledgement received from IoT Hub for the telemetry message sent.
  private static class EventCallback implements MessageSentCallback {
    @Override
    public void onMessageSent(Message sentMessage, IotHubClientException exception, Object callbackContext) {
      System.out.println("IoT Hub responded to message with status: " + (exception == null ? IotHubStatusCode.OK.toString()
          : exception.getStatusCode()));
        if (callbackContext != null) {
          synchronized (callbackContext) {
            callbackContext.notify();
          }
        }
    }
  }



  private static class MessageSender implements Runnable {
    public void run() {
      try {
        // Initialize the simulated telemetry.
        double minTemperature = 20;
        double minHumidity = 60;
        String successStatus = "success";
        String errorStatus = "error";
        Random rand = new Random();

        int counter = 0;
        while (counter < 10) {
          // Simulate telemetry.
          counter++;
          double currentTemperature = minTemperature + rand.nextDouble() * 15;
          double currentHumidity = minHumidity + rand.nextDouble() * 20;
          TelemetryDataPoint telemetryDataPoint = new TelemetryDataPoint();
          telemetryDataPoint.temperature = currentTemperature;
          telemetryDataPoint.humidity = currentHumidity;
          telemetryDataPoint.status = (currentTemperature > 30) ? errorStatus : successStatus;

          // Add the telemetry to the message body as JSON.
          String msgStr = telemetryDataPoint.serialize();
          Message msg = new Message(msgStr);

          // Add a custom application property to the message.
          // An IoT hub can filter on these properties without access to the message body.
          msg.setProperty("temperatureAlert", (currentTemperature > 30) ? "true" : "false");
          msg.setContentType("application/json");
          msg.setContentEncoding("utf-8");

          System.out.println("Sending message: " + msgStr);

          Object lockobj = new Object();

          // Send the message.
          EventCallback callback = new EventCallback();
          client.sendEventAsync(msg, callback, lockobj);

          synchronized (lockobj) {
            lockobj.wait();
          }
          Thread.sleep(1000);
        }
      } catch (InterruptedException e) {
        System.out.println("Finished.");
      }
    }
  }



  public static void main(String[] args) throws IOException, URISyntaxException, IotHubClientException {
    if (connString == null || connString.trim().isEmpty()) {
      throw new IllegalStateException("Environment variable CONN_STRING is not set.");
    }

    // Connect to the IoT hub.
    client = new DeviceClient(connString, protocol);
    
    // Open a connection from the device client.
    // Boolean parameter configures retry behavior (false => no retry).
    client.open(false);

    //C2D case
    // Register the cloud-to-device message callback.
    client.setMessageCallback(new CloudToDeviceMessageCallback(), null);
    System.out.println("Listening for cloud-to-device messages...");

    //D2C case
    // Create new thread and start sending messages
//    MessageSender sender = new MessageSender();
//    ExecutorService executor = Executors.newFixedThreadPool(1);
//    executor.execute(sender);

    // Stop the application.
    System.out.println("Press ENTER to exit.");
    System.in.read();
//    executor.shutdownNow();
    client.close();
  }
}
