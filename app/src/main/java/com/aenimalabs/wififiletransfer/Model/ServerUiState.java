package com.aenimalabs.wififiletransfer.Model;
import java.io.File;

public class ServerUiState {
    public final boolean running;
    public final String ipAddress;
    public final int port;
    public final File rooDirectory;
    public final String statusMessage;
    public File rootDirectory;


    public ServerUiState(boolean running, String ipAddress, int port, File rooDirectory, String statusMessage) {
        this.running = running;
        this.ipAddress = ipAddress;
        this.port = port;
        this.rooDirectory = rooDirectory;
        this.statusMessage = statusMessage;
    }

    public String getServerUrl() {
        return "http://" +  ipAddress + ":" + port;
    }
}

