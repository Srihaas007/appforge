package {{packageName}};

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class NoteRepository {
    
    private static final String PREFS_NAME = "notes_storage";
    private static final String KEY_NOTES = "notes";
    
    private final SharedPreferences prefs;
    
    public NoteRepository(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
    
    public List<Note> getAllNotes() {
        List<Note> notes = new ArrayList<>();
        String json = prefs.getString(KEY_NOTES, "[]");
        
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                Note note = new Note(
                    obj.getString("id"),
                    obj.getString("title"),
                    obj.getString("content"),
                    obj.getLong("createdAt"),
                    obj.getLong("updatedAt")
                );
                notes.add(note);
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }
        
        Collections.sort(notes, (a, b) -> Long.compare(b.getUpdatedAt(), a.getUpdatedAt()));
        
        return notes;
    }
    
    public Note getNote(String id) {
        List<Note> notes = getAllNotes();
        for (Note note : notes) {
            if (note.getId().equals(id)) {
                return note;
            }
        }
        return null;
    }
    
    public void saveNote(Note note) {
        List<Note> notes = getAllNotes();
        
        int existingIndex = -1;
        for (int i = 0; i < notes.size(); i++) {
            if (notes.get(i).getId().equals(note.getId())) {
                existingIndex = i;
                break;
            }
        }
        
        if (existingIndex >= 0) {
            notes.set(existingIndex, note);
        } else {
            notes.add(note);
        }
        
        saveAll(notes);
    }
    
    public void deleteNote(String id) {
        List<Note> notes = getAllNotes();
        notes.removeIf(note -> note.getId().equals(id));
        saveAll(notes);
    }
    
    private void saveAll(List<Note> notes) {
        try {
            JSONArray array = new JSONArray();
            for (Note note : notes) {
                JSONObject obj = new JSONObject();
                obj.put("id", note.getId());
                obj.put("title", note.getTitle());
                obj.put("content", note.getContent());
                obj.put("createdAt", note.getCreatedAt());
                obj.put("updatedAt", note.getUpdatedAt());
                array.put(obj);
            }
            
            prefs.edit().putString(KEY_NOTES, array.toString()).apply();
        } catch (JSONException e) {
            e.printStackTrace();
        }
    }
}
