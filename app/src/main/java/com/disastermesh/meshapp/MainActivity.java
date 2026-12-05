
package com.disastermesh.meshapp;

import android.os.Bundle;
import android.util.Log;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.disastermesh.meshapp.db.MessageDatabase;
import com.disastermesh.meshapp.db.MessageRepository;

import java.util.List;

public class MainActivity extends AppCompatActivity {

    private MessageStore messageStore;
    private MessageRepository messageRepository;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main),
                (v, insets) -> {
                    Insets systemBars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars()
                    );

                    v.setPadding(
                            systemBars.left,
                            systemBars.top,
                            systemBars.right,
                            systemBars.bottom
                    );

                    return insets;
                }
        );

        messageStore = new MessageStore();

        MessageDatabase database = MessageDatabase.create(
                getApplicationContext()
        );

        messageRepository = new MessageRepository(
                database,
                messageStore
        );
        messageRepository.getAllReports(new MessageRepository.LoadCallback() {

            @Override
            public void onLoaded(List<Message> messages) {
                Log.d(
                        "DisasterMesh",
                        "Room database loaded successfully. Total messages: "
                                + messages.size()
                );
            }

            @Override
            public void onError(Exception error) {
                Log.e(
                        "DisasterMesh",
                        "Failed to load messages from Room",
                        error
                );
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (messageRepository != null) {
            messageRepository.shutdown();
        }
    }
}
