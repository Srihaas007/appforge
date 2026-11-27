package com.appforge.app.ai.provider

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow

/**
 * Mock AI provider for testing.
 * Generates deterministic responses based on input patterns.
 */
class MockProvider : AiProvider {
    
    override val providerId = "mock"
    override val displayName = "Mock Provider (Testing)"
    override val requiresAuth = false
    
    private val _authState = MutableStateFlow<AuthState>(
        AuthState.Authenticated(UserInfo(
            id = "mock-user",
            email = "test@example.com",
            name = "Test User",
            plan = "mock"
        ))
    )
    override val authState: Flow<AuthState> = _authState
    
    override suspend fun isAuthenticated() = true
    
    override suspend fun getUserInfo() = UserInfo(
        id = "mock-user",
        email = "test@example.com",
        name = "Test User",
        plan = "mock"
    )
    
    override suspend fun chat(
        messages: List<ChatMessage>,
        tools: List<ToolDefinition>,
        options: ChatOptions
    ): Flow<ChatResponse> = flow {
        
        val lastMessage = messages.lastOrNull { it.role == MessageRole.USER }?.content ?: ""
        
        // Simulate network delay
        delay(500)
        
        // Generate response based on input patterns
        when {
            // Handle "create notes app" type requests
            lastMessage.contains("notes", ignoreCase = true) && 
            lastMessage.contains("app", ignoreCase = true) -> {
                emitNotesAppGeneration(this@flow, tools)
            }
            
            // Handle build error analysis
            lastMessage.contains("error", ignoreCase = true) ||
            lastMessage.contains("fix", ignoreCase = true) -> {
                emit(ChatResponse.TextDelta("I see the error. "))
                delay(100)
                emit(ChatResponse.TextDelta("The issue is with the import statement. "))
                delay(100)
                emit(ChatResponse.TextDelta("Let me fix that for you."))
                emit(ChatResponse.Done(FinishReason.STOP))
            }
            
            // Default conversational response
            else -> {
                val response = "I understand you want to: $lastMessage. How can I help you build this?"
                for (word in response.split(" ")) {
                    emit(ChatResponse.TextDelta("$word "))
                    delay(50)
                }
                emit(ChatResponse.Done(FinishReason.STOP))
            }
        }
    }
    
    private suspend fun emitNotesAppGeneration(
        collector: kotlinx.coroutines.flow.FlowCollector<ChatResponse>,
        tools: List<ToolDefinition>
    ) {
        with(collector) {
            emit(ChatResponse.TextDelta("I'll create a simple notes app for you. "))
            delay(200)
            emit(ChatResponse.TextDelta("Let me set up the project structure."))
            delay(200)
            
            // Emit tool calls if tools are available
            if (tools.any { it.name == "project.create" }) {
                emit(ChatResponse.ToolCallRequest(ToolCall(
                    id = "call_1",
                    name = "project.create",
                    arguments = mapOf(
                        "name" to "OfflineNotes",
                        "packageName" to "com.example.offlinenotes"
                    )
                )))
            }
            
            if (tools.any { it.name == "file.write" }) {
                delay(500)
                emit(ChatResponse.TextDelta("\n\nWriting MainActivity..."))
                emit(ChatResponse.ToolCallRequest(ToolCall(
                    id = "call_2",
                    name = "file.write",
                    arguments = mapOf(
                        "projectId" to "PLACEHOLDER_PROJECT_ID",
                        "path" to "src/main/java/com/example/offlinenotes/MainActivity.java",
                        "content" to generateNotesMainActivity()
                    )
                )))
            }
            
            emit(ChatResponse.Done(FinishReason.TOOL_CALLS))
        }
    }
    
    private fun generateNotesMainActivity(): String = """
        |package com.example.offlinenotes;
        |
        |import android.app.Activity;
        |import android.os.Bundle;
        |import android.widget.EditText;
        |import android.widget.LinearLayout;
        |import android.widget.Button;
        |import android.widget.TextView;
        |import android.widget.ScrollView;
        |import android.view.ViewGroup.LayoutParams;
        |import java.util.ArrayList;
        |import java.util.List;
        |
        |public class MainActivity extends Activity {
        |    private List<String> notes = new ArrayList<>();
        |    private LinearLayout notesContainer;
        |    private EditText noteInput;
        |    
        |    @Override
        |    protected void onCreate(Bundle savedInstanceState) {
        |        super.onCreate(savedInstanceState);
        |        
        |        LinearLayout mainLayout = new LinearLayout(this);
        |        mainLayout.setOrientation(LinearLayout.VERTICAL);
        |        mainLayout.setPadding(32, 32, 32, 32);
        |        
        |        TextView title = new TextView(this);
        |        title.setText("Offline Notes");
        |        title.setTextSize(24);
        |        mainLayout.addView(title);
        |        
        |        noteInput = new EditText(this);
        |        noteInput.setHint("Enter a note...");
        |        mainLayout.addView(noteInput);
        |        
        |        Button addButton = new Button(this);
        |        addButton.setText("Add Note");
        |        addButton.setOnClickListener(v -> addNote());
        |        mainLayout.addView(addButton);
        |        
        |        ScrollView scrollView = new ScrollView(this);
        |        notesContainer = new LinearLayout(this);
        |        notesContainer.setOrientation(LinearLayout.VERTICAL);
        |        scrollView.addView(notesContainer);
        |        
        |        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
        |            LayoutParams.MATCH_PARENT, 0, 1.0f);
        |        mainLayout.addView(scrollView, scrollParams);
        |        
        |        setContentView(mainLayout);
        |    }
        |    
        |    private void addNote() {
        |        String note = noteInput.getText().toString().trim();
        |        if (!note.isEmpty()) {
        |            notes.add(note);
        |            
        |            TextView noteView = new TextView(this);
        |            noteView.setText("• " + note);
        |            noteView.setPadding(0, 8, 0, 8);
        |            notesContainer.addView(noteView);
        |            
        |            noteInput.setText("");
        |        }
        |    }
        |}
    """.trimMargin()
    
    override suspend fun signOut() {
        _authState.value = AuthState.NotAuthenticated
    }
}
