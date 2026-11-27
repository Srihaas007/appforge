package {{packageName}};

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.List;

public class MainActivity extends Activity {
    
    private NoteRepository repository;
    private ListView notesList;
    private List<Note> notes;
    private ArrayAdapter<Note> adapter;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        repository = new NoteRepository(this);
        
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(16, 16, 16, 16);
        
        TextView title = new TextView(this);
        title.setText("Offline Notes");
        title.setTextSize(24);
        title.setPadding(0, 0, 0, 16);
        layout.addView(title);
        
        Button addButton = new Button(this);
        addButton.setText("+ New Note");
        addButton.setOnClickListener(v -> {
            Intent intent = new Intent(this, NoteEditActivity.class);
            startActivity(intent);
        });
        layout.addView(addButton);
        
        notesList = new ListView(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        );
        params.topMargin = 16;
        layout.addView(notesList, params);
        
        setContentView(layout);
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        loadNotes();
    }
    
    private void loadNotes() {
        notes = repository.getAllNotes();
        
        adapter = new ArrayAdapter<Note>(this, android.R.layout.simple_list_item_2, android.R.id.text1, notes) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View view = super.getView(position, convertView, parent);
                
                Note note = notes.get(position);
                
                TextView text1 = view.findViewById(android.R.id.text1);
                TextView text2 = view.findViewById(android.R.id.text2);
                
                text1.setText(note.getTitle());
                text2.setText(note.getPreview());
                
                return view;
            }
        };
        
        notesList.setAdapter(adapter);
        
        notesList.setOnItemClickListener((parent, view, position, id) -> {
            Note note = notes.get(position);
            Intent intent = new Intent(this, NoteEditActivity.class);
            intent.putExtra("noteId", note.getId());
            startActivity(intent);
        });
        
        notesList.setOnItemLongClickListener((parent, view, position, id) -> {
            Note note = notes.get(position);
            repository.deleteNote(note.getId());
            loadNotes();
            return true;
        });
    }
}
