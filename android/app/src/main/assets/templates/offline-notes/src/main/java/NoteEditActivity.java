package {{packageName}};

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public class NoteEditActivity extends Activity {
    
    private NoteRepository repository;
    private Note note;
    private EditText titleInput;
    private EditText contentInput;
    private boolean hasChanges = false;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        repository = new NoteRepository(this);
        
        String noteId = getIntent().getStringExtra("noteId");
        if (noteId != null) {
            note = repository.getNote(noteId);
        }
        if (note == null) {
            note = new Note();
        }
        
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(16, 16, 16, 16);
        
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        
        Button backButton = new Button(this);
        backButton.setText("←");
        backButton.setOnClickListener(v -> finish());
        toolbar.addView(backButton);
        
        View spacer = new View(this);
        LinearLayout.LayoutParams spacerParams = new LinearLayout.LayoutParams(
            0, 1, 1f
        );
        toolbar.addView(spacer, spacerParams);
        
        Button saveButton = new Button(this);
        saveButton.setText("Save");
        saveButton.setOnClickListener(v -> saveNote());
        toolbar.addView(saveButton);
        
        layout.addView(toolbar);
        
        titleInput = new EditText(this);
        titleInput.setHint("Title");
        titleInput.setTextSize(20);
        titleInput.setText(note.getTitle().equals("Untitled") ? "" : note.getTitle());
        titleInput.addTextChangedListener(changeWatcher);
        layout.addView(titleInput);
        
        contentInput = new EditText(this);
        contentInput.setHint("Write your note here...");
        contentInput.setMinLines(10);
        contentInput.setGravity(android.view.Gravity.TOP);
        contentInput.setText(note.getContent());
        contentInput.addTextChangedListener(changeWatcher);
        
        LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT
        );
        contentParams.topMargin = 16;
        layout.addView(contentInput, contentParams);
        
        setContentView(layout);
    }
    
    private TextWatcher changeWatcher = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        
        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            hasChanges = true;
        }
        
        @Override
        public void afterTextChanged(Editable s) {}
    };
    
    private void saveNote() {
        note.setTitle(titleInput.getText().toString().trim());
        note.setContent(contentInput.getText().toString());
        repository.saveNote(note);
        hasChanges = false;
        finish();
    }
    
    @Override
    public void onBackPressed() {
        if (hasChanges) {
            saveNote();
        } else {
            super.onBackPressed();
        }
    }
}
