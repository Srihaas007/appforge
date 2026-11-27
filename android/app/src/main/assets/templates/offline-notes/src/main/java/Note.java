package {{packageName}};

import java.util.UUID;

public class Note {
    
    private String id;
    private String title;
    private String content;
    private long createdAt;
    private long updatedAt;
    
    public Note() {
        this.id = UUID.randomUUID().toString();
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
    }
    
    public Note(String id, String title, String content, long createdAt, long updatedAt) {
        this.id = id;
        this.title = title;
        this.content = content;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }
    
    public String getId() {
        return id;
    }
    
    public void setId(String id) {
        this.id = id;
    }
    
    public String getTitle() {
        return title != null && !title.isEmpty() ? title : "Untitled";
    }
    
    public void setTitle(String title) {
        this.title = title;
        this.updatedAt = System.currentTimeMillis();
    }
    
    public String getContent() {
        return content != null ? content : "";
    }
    
    public void setContent(String content) {
        this.content = content;
        this.updatedAt = System.currentTimeMillis();
    }
    
    public long getCreatedAt() {
        return createdAt;
    }
    
    public long getUpdatedAt() {
        return updatedAt;
    }
    
    public String getPreview() {
        String text = getContent();
        if (text.length() > 50) {
            return text.substring(0, 47) + "...";
        }
        return text.isEmpty() ? "Empty note" : text;
    }
    
    @Override
    public String toString() {
        return getTitle();
    }
}
