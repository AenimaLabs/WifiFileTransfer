package com.aenimalabs.wififiletransfer.View;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;


import android.app.Activity;


import com.aenimalabs.wififiletransfer.R;
import com.aenimalabs.wififiletransfer.Model.ServerUiState;
import com.aenimalabs.wififiletransfer.ViewModel.FileServerViewModel;

public class MainActivity extends Activity implements FileServerViewModel.StateObserver {
    private static final int DEFAULT_PORT = 8080;
    private static FileServerViewModel sViewModel;

    private FileServerViewModel viewModel;
    private TextView tvStatus;
    private TextView tvDetails;
    private Button btnToggleServer;
    private Button btnRefreshIp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvDetails = findViewById(R.id.tvDetails);
        btnToggleServer = findViewById(R.id.btnToggleServer);
        btnRefreshIp = findViewById(R.id.btnRefreshIp);

        if (sViewModel == null) {
            sViewModel = new FileServerViewModel(this, DEFAULT_PORT);
            sViewModel.startServer();
        }
        viewModel = sViewModel;

        btnToggleServer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                viewModel.toggleServer();
            }
        });

        btnRefreshIp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                viewModel.refreshIp();
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        viewModel.attachObserver(this);
    }

    @Override
    protected void onStop() {
        viewModel.detachObserver();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing() && viewModel != null) {
            viewModel.onCleared();
            sViewModel = null;
        }
    }

    @Override
    public void onStateChanged(ServerUiState state) {
        if (state == null || tvStatus == null || tvDetails == null || btnToggleServer == null) {
            return;
        }
        String rootPath = (state.rootDirectory != null)
                ? state.rootDirectory.getAbsolutePath()
                : "(sin carpeta)";
        tvStatus.setText(state.statusMessage != null ? state.statusMessage : "");
        tvDetails.setText(
                "URL: " + state.getServerUrl()
                        + "\nIP WiFi: " + state.ipAddress
                        + "\nPuerto: " + state.port
                        + "\nCarpeta: " + rootPath
        );
        btnToggleServer.setText(state.running ? "Detener servidor" : "Iniciar servidor");
    }
}