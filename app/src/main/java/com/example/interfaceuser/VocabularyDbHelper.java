package com.example.interfaceuser;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public class VocabularyDbHelper extends SQLiteOpenHelper {

    public VocabularyDbHelper(Context context) {
        super(context.getApplicationContext(), "vocabulary.db", null, 2);
    }

    public static final class SavedWord {
        public final long id;
        public final String baseForm;
        public final String partOfSpeech;
        public final String meaning;

        public SavedWord(
                long id,
                String baseForm,
                String partOfSpeech,
                String meaning
        ) {
            this.id = id;
            this.baseForm = baseForm;
            this.partOfSpeech = partOfSpeech;
            this.meaning = meaning;
        }
    }

    public static final class Wordbook {
        public final long id;
        public final String name;

        public Wordbook(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static final class SaveResult {
        public final Wordbook wordbook;
        public final int addedCount;

        public SaveResult(Wordbook wordbook, int addedCount) {
            this.wordbook = wordbook;
            this.addedCount = addedCount;
        }
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    private void createWordbooksTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE wordbooks ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL)");
    }

    private void createWordsTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE words ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "wordbook_id INTEGER NOT NULL REFERENCES wordbooks(id), "
                + "base_form TEXT NOT NULL, part_of_speech TEXT NOT NULL, "
                + "meaning TEXT NOT NULL DEFAULT '', "
                + "UNIQUE(wordbook_id, base_form, part_of_speech))");
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        createWordbooksTable(db);
        createWordsTable(db);
    }

    @Override
    // 기존 데이터 이전
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            createWordbooksTable(db);
            db.execSQL("ALTER TABLE words RENAME TO words_old");
            createWordsTable(db);
            try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM words_old", null)) {
                cursor.moveToFirst();
                if (cursor.getLong(0) > 0) {
                    ContentValues book = new ContentValues();
                    book.put("name", "기존 단어장");
                    long bookId = db.insertOrThrow("wordbooks", null, book);
                    db.execSQL("INSERT INTO words "
                                    + "(id, wordbook_id, base_form, part_of_speech, meaning) "
                                    + "SELECT id, ?, base_form, part_of_speech, meaning FROM words_old",
                            new Object[]{bookId});
                }
            }
            db.execSQL("DROP TABLE words_old");
        }
    }

    public List<Wordbook> getWordbooks() {
        List<Wordbook> books = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id, name FROM wordbooks ORDER BY id ASC", null)) {
            while (cursor.moveToNext()) {
                books.add(new Wordbook(cursor.getLong(0), cursor.getString(1)));
            }
        }
        return books;
    }

    public SaveResult saveWords(long selectedBookId, List<JapaneseWordSplitter.Word> words) {
        if (words == null || words.isEmpty()) {
            throw new IllegalArgumentException("저장할 단어가 없습니다.");
        }
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long bookId = selectedBookId;
            String bookName;
            if (bookId == -1) {
                ContentValues book = new ContentValues();
                book.put("name", "새 단어장");
                bookId = db.insertOrThrow("wordbooks", null, book);
                bookName = "새 단어장 " + bookId;
                book.put("name", bookName);
                db.update("wordbooks", book, "id = ?", new String[]{String.valueOf(bookId)});
            } else {
                try (Cursor cursor = db.rawQuery("SELECT name FROM wordbooks WHERE id = ?",
                        new String[]{String.valueOf(bookId)})) {
                    if (!cursor.moveToFirst()) {
                        throw new IllegalArgumentException("선택한 단어장이 없습니다.");
                    }
                    bookName = cursor.getString(0);
                }
            }
            int count = addWords(db, bookId, words);
            db.setTransactionSuccessful();
            return new SaveResult(new Wordbook(bookId, bookName), count);
        } finally {
            db.endTransaction();
        }
    }

    private int addWords(SQLiteDatabase db, long bookId, List<JapaneseWordSplitter.Word> words) {
        int addedCount = 0;
        for (JapaneseWordSplitter.Word word : words) {
            ContentValues values = new ContentValues();
            values.put("wordbook_id", bookId);
            values.put("base_form", word.baseForm);
            values.put("part_of_speech", word.partOfSpeech);
            values.put("meaning", word.meaning);
            long result = db.insertWithOnConflict("words", null, values,
                    SQLiteDatabase.CONFLICT_IGNORE);
            if (result != -1) {
                addedCount++;
            } else if (!word.meaning.isEmpty()) {
                ContentValues meaning = new ContentValues();
                meaning.put("meaning", word.meaning);
                db.update("words", meaning,
                        "wordbook_id = ? AND base_form = ? AND part_of_speech = ? AND meaning = ''",
                        new String[]{String.valueOf(bookId), word.baseForm, word.partOfSpeech});
            }
        }
        return addedCount;
    }

    public List<SavedWord> getWords(long bookId) {
        List<SavedWord> words = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id, base_form, part_of_speech, meaning FROM words "
                        + "WHERE wordbook_id = ? ORDER BY id ASC",
                new String[]{String.valueOf(bookId)})) {
            while (cursor.moveToNext()) {
                words.add(new SavedWord(cursor.getLong(0), cursor.getString(1),
                        cursor.getString(2), cursor.getString(3)));
            }
        }
        return words;
    }

    public List<SavedWord> getAllWords() {
        List<SavedWord> words = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.rawQuery(
                "SELECT id, base_form, part_of_speech, meaning " +
                        "FROM words ORDER BY id ASC",
                null
        )) {
            while (cursor.moveToNext()) {
                words.add(new SavedWord(
                        cursor.getLong(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3)
                ));
            }
        }

        return words;
    }

    public void fillMissingMeanings(JapaneseDictionary dictionary) {
        List<SavedWord> savedWords = getAllWords();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (SavedWord word : savedWords) {
                if (!word.meaning.isEmpty()) continue;
                String meaning = dictionary.findMeaning(word.baseForm, word.partOfSpeech);
                if (meaning.isEmpty()) continue;
                ContentValues values = new ContentValues();
                values.put("meaning", meaning);
                db.update("words", values, "id = ? AND meaning = ''",
                        new String[]{String.valueOf(word.id)});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public SaveResult saveNewBook(String title, List<JapaneseWordSplitter.Word> words) {
        if (title == null || title.trim().isEmpty()) throw new IllegalArgumentException("이름 없음");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            SaveResult result = saveWords(-1, words);
            ContentValues values = new ContentValues();
            values.put("name", title.trim());
            db.update("wordbooks", values, "id = ?", new String[]{String.valueOf(result.wordbook.id)});
            db.setTransactionSuccessful();
            return new SaveResult(new Wordbook(result.wordbook.id, title.trim()), result.addedCount);
        } finally { db.endTransaction(); }
    }

    // 단어장 합치기
    public SaveResult mergeBooks(List<Long> ids, String title) {
        java.util.LinkedHashSet<Long> selected = new java.util.LinkedHashSet<>(ids);
        if (selected.size() < 2) throw new IllegalArgumentException("두 개 이상 선택");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            java.util.LinkedHashMap<String, JapaneseWordSplitter.Word> unique = new java.util.LinkedHashMap<>();
            for (long id : selected) {
                try (Cursor cursor = db.rawQuery("SELECT id FROM wordbooks WHERE id = ?",
                        new String[]{String.valueOf(id)})) {
                    if (!cursor.moveToFirst()) throw new IllegalArgumentException("단어장 없음");
                }
                for (SavedWord saved : getWords(id)) {
                    String key = saved.baseForm + "\u0000" + saved.partOfSpeech;
                    JapaneseWordSplitter.Word word = unique.get(key);
                    if (word == null) {
                        word = new JapaneseWordSplitter.Word(saved.baseForm, saved.partOfSpeech);
                        unique.put(key, word);
                    }
                    if (!saved.meaning.isEmpty()) {
                        java.util.LinkedHashSet<String> meanings = new java.util.LinkedHashSet<>();
                        if (!word.meaning.isEmpty()) java.util.Collections.addAll(meanings, word.meaning.split("\\n"));
                        java.util.Collections.addAll(meanings, saved.meaning.split("\\n"));
                        word.meaning = android.text.TextUtils.join("\n", meanings);
                    }
                }
            }
            SaveResult result = saveNewBook(title, new ArrayList<>(unique.values()));
            if (result.addedCount != unique.size() || getWords(result.wordbook.id).size() != unique.size()) {
                throw new IllegalStateException("합친 단어장 저장 실패");
            }
            for (long id : selected) {
                String[] args = {String.valueOf(id)};
                db.delete("words", "wordbook_id = ?", args);
                if (db.delete("wordbooks", "id = ?", args) != 1) {
                    throw new IllegalStateException("원본 단어장 삭제 실패");
                }
            }
            db.setTransactionSuccessful();
            return result;
        } finally { db.endTransaction(); }
    }
    public boolean deleteWordbook(long id) {
        android.database.sqlite.SQLiteDatabase db = getWritableDatabase();
        String[] args = {String.valueOf(id)};
        db.beginTransaction();
        try {
            db.delete("words", "wordbook_id = ?", args);
            int count = db.delete("wordbooks", "id = ?", args);
            db.setTransactionSuccessful();
            return count == 1;
        } finally {
            db.endTransaction();
        }
    }
}
