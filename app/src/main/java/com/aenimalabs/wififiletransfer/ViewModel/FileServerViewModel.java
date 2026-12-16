package com.aenimalabs.wififiletransfer.ViewModel;


import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;


import com.aenimalabs.wififiletransfer.Model.ServerUiState;
import com.aenimalabs.wififiletransfer.Model.WifiIpHelper;
import com.aenimalabs.wififiletransfer.Model.MiniWifiFileServer;


import java.io.File;

public class FileServerViewModel implements MiniWifiFileServer.ServerListener {

    public interface StateObserver {
        void onStateChanged(ServerUiState newState);
    }

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private MiniWifiFileServer server;
    private StateObserver observer;
    private ServerUiState currentState;

    public FileServerViewModel(Context context, int defaultPort) {
        this.appContext = context.getApplicationContext();
        File rootDir = Environment.getExternalStorageDirectory();
        if (rootDir == null || (!rootDir.exists() && !rootDir.mkdir())){
            rootDir = appContext.getExternalFilesDir(null);
        }
        if (rootDir == null){
            rootDir = appContext.getFilesDir();
        }
        if (rootDir != null && !rootDir.exists()){
            rootDir.mkdirs();
        }
        String ip = WifiIpHelper.getLocalIpv4(appContext);
        this.currentState = new ServerUiState(
                false,
                ip,
                defaultPort,
                rootDir,
                "Servidor detenido"
        );
    }

    public void attachObserver(StateObserver observer) {
        this.observer = observer;
        notifyObserver(currentState);
    }

    public void detachObserver() {
        this.observer = null;
    }

    public void startServer() {
        String ip = WifiIpHelper.getLocalIpv4(appContext);
        int port = currentState.port;
        File root = currentState.rootDirectory;

        if (root == null) {
            root = Environment.getExternalStorageDirectory();
        }
        if (root == null) {
            root = appContext.getExternalFilesDir(null);
        }
        if (root == null) {
            root = appContext.getFilesDir();
        }
        if (root != null && !root.exists()) {
            root.mkdirs();}

        if (server != null) {
            server.stop();
        }
        server = new MiniWifiFileServer(port, root, this);
        server.start();

        ServerUiState next = new ServerUiState(
                true,
                ip,
                port,
                root,
                "Activo en http://" + ip + ":" + port
        );
        updateState(next);
    }

    public void stopServer() {
        if (server != null) {
            server.stop();
            server = null;
        }
        String ip = WifiIpHelper.getLocalIpv4(appContext);
        updateState(new ServerUiState(
                false,
                ip,
                currentState.port,
                currentState.rootDirectory,
                "Servidor detenido"
        ));
    }

    public void toggleServer() {
        if (currentState.running) {
            stopServer();
        } else {
            startServer();
        }
    }

    public void refreshIp() {
        String ip = WifiIpHelper.getLocalIpv4(appContext);
        String msg = currentState.running
                ? "Activo en http://" + ip + ":" + currentState.port
                : "Servidor detenido";
        updateState(new ServerUiState(
                currentState.running,
                ip,
                currentState.port,
                currentState.rootDirectory,
                msg
        ));
    }

    @Override
    public void onServerError(final String message) {
        updateState(new ServerUiState(
                false,
                WifiIpHelper.getLocalIpv4(appContext),
                currentState.port,
                currentState.rootDirectory,
                message
        ));
    }

    public void onCleared() {
        stopServer();
    }

    private void updateState(final ServerUiState nextState) {
        currentState = nextState;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                notifyObserver(nextState);
            }
        });
    }

    private void notifyObserver(ServerUiState state) {
        if (observer != null) {
            observer.onStateChanged(state);
        }
    }
}