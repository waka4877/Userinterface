package com.example.interfaceuser;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

public class TranslateWordActivity extends Activity {

    private EditText etKey, etMeaning, etWord;
    private Spinner spPos;
    private Button btnKeySave, btnKeyChange, btnTranslate, btnSave, btnBack;
    private TextView tvBook;
    private View keyLayout;
    private VocabularyDbHelper dbHelper;
    private SharedPreferences prefs;
    private long bookId = -1;
    private final String[] posValues = {"名詞", "動詞", "形容詞", "副詞", "その他"};
    private static final String DEEPL_KEY = "6f660168-ba75-4038-9869-a40141d7e9f6:fx";

    private String getKey() {
        String saved = prefs.getString("api_key", "");
        if (!saved.isEmpty()) {
            return saved;
        }
        return DEEPL_KEY;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_translate_word);

        etKey = findViewById(R.id.trKeyInput);
        etMeaning = findViewById(R.id.trMeaning);
        etWord = findViewById(R.id.trWord);
        spPos = findViewById(R.id.trPos);
        btnKeySave = findViewById(R.id.trKeySave);
        btnKeyChange = findViewById(R.id.trKeyChange);
        btnTranslate = findViewById(R.id.trTranslate);
        btnSave = findViewById(R.id.trSave);
        btnBack = findViewById(R.id.trBack);
        tvBook = findViewById(R.id.trBookText);
        keyLayout = findViewById(R.id.trKeyLayout);

        dbHelper = new VocabularyDbHelper(this);
        prefs = getSharedPreferences("deepl_prefs", MODE_PRIVATE);

        spPos.setAdapter(new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"명사", "동사", "형용사", "부사", "기타"}));

        bookId = getIntent().getLongExtra("bookId", -1);
        String bookName = getIntent().getStringExtra("bookName");
        if (bookId != -1 && bookName != null) {
            tvBook.setText("선택된 단어장: " + bookName);
        }

        showKeyLayout();

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        btnKeySave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String key = etKey.getText().toString().trim();
                if (key.isEmpty()) {
                    etKey.setError("키를 입력해주세요.");
                    return;
                }
                prefs.edit().putString("api_key", key).apply();
                etKey.setText("");
                showKeyLayout();
                Toast.makeText(TranslateWordActivity.this, "키를 저장했어요", Toast.LENGTH_SHORT).show();
            }
        });

        btnKeyChange.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.edit().remove("api_key").apply();
                showKeyLayout();
            }
        });

        btnTranslate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                translate();
            }
        });

        btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveWord();
            }
        });
    }

    private void showKeyLayout() {
        if (!DEEPL_KEY.isEmpty()) {
            keyLayout.setVisibility(View.GONE);
            btnKeyChange.setVisibility(View.GONE);
            return;
        }
        String key = prefs.getString("api_key", "");
        if (key.isEmpty()) {
            keyLayout.setVisibility(View.VISIBLE);
            btnKeyChange.setVisibility(View.GONE);
        } else {
            keyLayout.setVisibility(View.GONE);
            btnKeyChange.setVisibility(View.VISIBLE);
        }
    }

    private void translate() {
        final String meaning = etMeaning.getText().toString().trim();
        final String key = getKey();

        if (key.isEmpty()) {
            Toast.makeText(this, "먼저 DeepL 키를 저장해주세요", Toast.LENGTH_SHORT).show();
            return;
        }
        if (meaning.isEmpty()) {
            etMeaning.setError("뜻을 입력해주세요.");
            return;
        }

        btnTranslate.setEnabled(false);

        new Thread(new Runnable() {
            @Override
            public void run() {
                String result = null;
                String error = null;
                try {
                    String host = key.endsWith(":fx") ? "https://api-free.deepl.com" : "https://api.deepl.com";
                    URL url = new URL(host + "/v2/translate");
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(10000);
                    conn.setRequestProperty("Authorization", "DeepL-Auth-Key " + key);
                    conn.setRequestProperty("Content-Type", "application/json");
                    conn.setDoOutput(true);

                    JSONObject body = new JSONObject();
                    JSONArray texts = new JSONArray();
                    texts.put(meaning);
                    body.put("text", texts);
                    body.put("target_lang", "JA");
                    body.put("source_lang", "KO");

                    OutputStream os = conn.getOutputStream();
                    os.write(body.toString().getBytes("UTF-8"));
                    os.close();

                    int code = conn.getResponseCode();
                    if (code == 200) {
                        InputStream is = conn.getInputStream();
                        java.util.Scanner sc = new java.util.Scanner(is, "UTF-8").useDelimiter("\\A");
                        String text = sc.hasNext() ? sc.next() : "";
                        is.close();
                        JSONObject json = new JSONObject(text);
                        result = json.getJSONArray("translations").getJSONObject(0).getString("text");
                    } else if (code == 403) {
                        error = "DeepL 키가 올바르지 않아요 (403)";
                    } else if (code == 456) {
                        error = "DeepL 무료 사용량을 모두 썼어요 (456)";
                    } else if (code == 429) {
                        error = "요청이 너무 많아요. 잠시 후 다시 해주세요 (429)";
                    } else {
                        error = "번역 실패: " + code;
                    }
                    conn.disconnect();
                } catch (Exception e) {
                    error = "인터넷 연결을 확인해 주세요";
                }

                final String finalResult = result;
                final String finalError = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) {
                            return;
                        }
                        btnTranslate.setEnabled(true);
                        if (finalResult != null) {
                            etWord.setText(finalResult);
                        } else {
                            Toast.makeText(TranslateWordActivity.this, finalError, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    private void saveWord() {
        final String text = etWord.getText().toString().trim();
        final String meaning = etMeaning.getText().toString().trim();

        if (text.isEmpty()) {
            etWord.setError("단어를 입력해주세요.");
            return;
        }
        if (meaning.isEmpty()) {
            etMeaning.setError("뜻을 입력해주세요.");
            return;
        }

        final JapaneseWordSplitter.Word word = new JapaneseWordSplitter.Word(
                text, posValues[spPos.getSelectedItemPosition()]);
        word.meaning = meaning;
        final List<JapaneseWordSplitter.Word> words = new ArrayList<JapaneseWordSplitter.Word>();
        words.add(word);

        btnSave.setEnabled(false);

        new Thread(new Runnable() {
            @Override
            public void run() {
                String message;
                boolean ok = false;
                try {
                    VocabularyDbHelper.SaveResult saved = dbHelper.saveWords(bookId, words);
                    if (saved.addedCount == 0) {
                        message = "이미 저장된 단어예요";
                    } else {
                        message = saved.wordbook.name + "에 단어를 저장했어요";
                        ok = true;
                    }
                } catch (Exception e) {
                    message = "저장에 실패했어요";
                }

                final String finalMessage = message;
                final boolean finalOk = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) {
                            return;
                        }
                        btnSave.setEnabled(true);
                        Toast.makeText(TranslateWordActivity.this, finalMessage, Toast.LENGTH_SHORT).show();
                        if (finalOk) {
                            finish();
                        }
                    }
                });
            }
        }).start();
    }
}
