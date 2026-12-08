package com.example.interfaceuser;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class WordbookActivity extends Activity {

    private EditText inputText;
    private Button splitButton;
    private TextView resultText;
    private VocabularyDbHelper dbHelper;
    private JapaneseDictionary dictionary;
    private Button selectWordbookButton;
    private TextView selectedWordbookText;
    private long selectedWordbookId = -1; // -1은 단어장 미선택
    private String selectedWordbookName = "";
    private boolean hideWords;
    private boolean hideMeanings;
    private List<VocabularyDbHelper.SavedWord> displayedWords = new ArrayList<>();

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private final JapaneseWordSplitter splitter =
            new JapaneseWordSplitter();

    private String toKoreanPartOfSpeech(String pos) {
        if (pos == null) {
            return "기타";
        }

        switch (pos) { // kuromoji에서 한자로 받은 결과 한글로 변환
            case "名詞": return "명사";
            case "動詞": return "동사";
            case "形容詞": return "형용사";
            case "副詞": return "부사";
            case "助詞": return "조사";
            case "助動詞": return "조동사";
            case "連体詞": return "관형사";
            case "接続詞": return "접속사";
            case "感動詞": return "감탄사";
            case "接頭詞": return "접두사";
            case "記号": return "기호";
            default: return "기타";
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wordbook);

        inputText = findViewById(R.id.inputText);
        splitButton = findViewById(R.id.splitButton);
        resultText = findViewById(R.id.resultText);
        selectWordbookButton = findViewById(R.id.selectWordbookButton);
        selectedWordbookText = findViewById(R.id.selectedWordbookText);
        selectWordbookButton.setOnClickListener(view -> showWordbookSelection());
        if (savedInstanceState != null) {
            selectedWordbookId = savedInstanceState.getLong("selectedWordbookId", -1);
            selectedWordbookName = savedInstanceState.getString("selectedWordbookName", "");
        }
        if (savedInstanceState == null) {
            selectedWordbookId = getIntent().getLongExtra("bookId", -1);
            selectedWordbookName = getIntent().getStringExtra("bookName");
            if (selectedWordbookName == null) selectedWordbookName = "";
        } else {
            hideWords = savedInstanceState.getBoolean("hideWords", false);
            hideMeanings = savedInstanceState.getBoolean("hideMeanings", false);
        }
        updateWordbookLabel();
        if (getIntent().getBooleanExtra("returnToStudy", false)) {
            selectWordbookButton.setVisibility(android.view.View.GONE);
        }

        dbHelper = new VocabularyDbHelper(this);
        dictionary = new JapaneseDictionary(this);

        android.widget.CheckBox hideWordBox = findViewById(R.id.hideWords);
        android.widget.CheckBox hideMeaningBox = findViewById(R.id.hideMeanings);
        hideWordBox.setChecked(hideWords);
        hideMeaningBox.setChecked(hideMeanings);
        hideWordBox.setOnCheckedChangeListener((button, checked) -> {
            hideWords = checked;
            renderWords();
        });
        hideMeaningBox.setOnCheckedChangeListener((button, checked) -> {
            hideMeanings = checked;
            renderWords();
        });
        findViewById(R.id.manualAddButton).setOnClickListener(view -> showManualAdd());
        findViewById(R.id.translateAddButton).setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                android.content.Intent intent = new android.content.Intent(WordbookActivity.this, TranslateWordActivity.class);
                intent.putExtra("bookId", selectedWordbookId);
                intent.putExtra("bookName", selectedWordbookName);
                startActivity(intent);
            }
        });
        findViewById(R.id.backToBooks).setOnClickListener(view -> finish());
        loadVocabulary();
        if (savedInstanceState == null && "manual".equals(getIntent().getStringExtra("mode"))) {
            showManualAdd();
        }

        splitButton.setText("단어 추출 및 선택");

        splitButton.setOnClickListener(view -> {

            String text = inputText.getText().toString();

            if (text.trim().isEmpty()) {
                inputText.setError("일본어 글을 입력해주세요.");
                return;
            }

            setBusy(true);

            executor.execute(() -> {
                try {

                    List<JapaneseWordSplitter.Word> words =
                            splitter.extractVocabulary(text);
                    for (JapaneseWordSplitter.Word word : words) {
                        word.meaning = dictionary.findMeaning(word.baseForm, word.partOfSpeech);
                    }

                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }

                        setBusy(false);

                        if (words.isEmpty()) {
                            Toast.makeText(
                                    WordbookActivity.this,
                                    "추출된 단어가 없습니다.",
                                    Toast.LENGTH_SHORT
                            ).show();
                            return;
                        }


                        showWordSelectionDialog(words);
                    });

                } catch (RuntimeException error) {
                    showError("처리에 실패했습니다. 다시 시도해주세요.", error);
                }
            });
        });
    }

    @Override
    protected void onDestroy() {
        executor.execute(() -> {
            dictionary.close();
            dbHelper.close();
        });
        executor.shutdown();
        super.onDestroy();
    }

    private void loadVocabulary() {
        setBusy(true);

        final long bookId = selectedWordbookId;
        executor.execute(() -> {
            try {
                dbHelper.fillMissingMeanings(dictionary);
                List<VocabularyDbHelper.SavedWord> words =
                        dbHelper.getWords(bookId);



                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    displayedWords = words;
                    renderWords();
                    setBusy(false);
                });



            } catch (RuntimeException error) {
                showError("처리에 실패했습니다. 다시 시도해주세요.", error);
            }
        });
    }

    // 단어 선택
    private void showWordSelectionDialog(
            List<JapaneseWordSplitter.Word> words
    ) {
        String[] labels = new String[words.size()];
        boolean[] checked = new boolean[words.size()];

        for (int i = 0; i < words.size(); i++) {
            JapaneseWordSplitter.Word word = words.get(i);

            labels[i] = word.baseForm
                    + " ["
                    + toKoreanPartOfSpeech(word.partOfSpeech)
                    + "]\n뜻 : "
                    + (word.meaning.isEmpty() ? "뜻 없음 (직접 입력 가능)" : word.meaning);

            checked[i] = true;
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(selectedWordbookId == -1
                        ? "새 단어장에 저장할 단어 선택"
                        : selectedWordbookName + "에 추가할 단어 선택")
                .setMultiChoiceItems(
                        labels,
                        checked,
                        (dialogInterface, which, isChecked) ->
                                checked[which] = isChecked
                )
                .setNegativeButton("취소", null)
                .setNeutralButton("뜻 수정", null)
                .setPositiveButton("선택한 단어 저장", null)
                .create();

        dialog.setOnShowListener(unused -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view ->
                    editMeaning(words, labels, dialog));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(view -> {
                        List<JapaneseWordSplitter.Word> selectedWords =
                                new ArrayList<>();

                        for (int i = 0; i < words.size(); i++) {
                            if (checked[i]) {
                                selectedWords.add(words.get(i));
                            }
                        }

                        if (selectedWords.isEmpty()) {
                            Toast.makeText(
                                    WordbookActivity.this,
                                    "저장할 단어를 하나 이상 선택해주세요.",
                                    Toast.LENGTH_SHORT
                            ).show();
                            return;
                        }

                        dialog.dismiss();
                        saveSelectedWords(selectedWords);
                    });
        });

        dialog.show();
    }
    private String formatVocabulary(
            List<VocabularyDbHelper.SavedWord> words
    ) {
        if (words.isEmpty()) {
            return "아직 저장된 단어가 없습니다.";
        }

        StringBuilder output = new StringBuilder();

        output.append("저장된 단어 · ")
                .append(words.size())
                .append("개\n\n");

        for (VocabularyDbHelper.SavedWord word : words) {
            output.append(hideWords ? "••••" : word.baseForm)
                    .append(" [")
                    .append(toKoreanPartOfSpeech(word.partOfSpeech))
                    .append("]\n")
                    .append("뜻 : ")
                    .append(hideMeanings ? "••••" : (word.meaning.isEmpty() ? "뜻 없음" : word.meaning))
                    .append("\n\n");
        }

        return output.toString();
    }
    // 단어 저장
    private void saveSelectedWords(
            List<JapaneseWordSplitter.Word> selectedWords
    ) {
        setBusy(true);
        final long targetBookId = selectedWordbookId;

        executor.execute(() -> {
            try {

                VocabularyDbHelper.SaveResult saved =
                        dbHelper.saveWords(targetBookId, selectedWords);
                int addedCount = saved.addedCount;

                List<VocabularyDbHelper.SavedWord> savedWords =
                        dbHelper.getWords(saved.wordbook.id);



                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    selectedWordbookId = saved.wordbook.id;
                    selectedWordbookName = saved.wordbook.name;
                    updateWordbookLabel();
                    displayedWords = savedWords;
                    renderWords();
                    setBusy(false);

                    String message = addedCount == 0
                            ? saved.wordbook.name + ": 새로 추가된 단어가 없습니다."
                            : saved.wordbook.name + "에 " + addedCount + "개 단어를 저장했습니다.";

                    Toast.makeText(
                            WordbookActivity.this,
                            message,
                            Toast.LENGTH_SHORT
                    ).show();
                    if (!getIntent().getBooleanExtra("returnToStudy", false)) {
                        android.content.Intent intent = new android.content.Intent(this, StudyActivity.class);
                        intent.putExtra("bookId", selectedWordbookId);
                        intent.putExtra("bookName", selectedWordbookName);
                        startActivity(intent);
                    }
                    finish();
                });

            } catch (RuntimeException error) {
                showError("처리에 실패했습니다. 다시 시도해주세요.", error);
            }
        });
    }

    // 단어와 뜻 가리기
    private void renderWords() {
        resultText.setText(selectedWordbookId == -1
                ? "단어장을 선택하지 않았습니다. 저장하면 새 단어장을 만듭니다."
                : formatVocabulary(displayedWords));
    }

    // 수동 추가
    private void showManualAdd() {
        android.widget.LinearLayout form = new android.widget.LinearLayout(this);
        form.setOrientation(android.widget.LinearLayout.VERTICAL);
        form.setPadding(24, 16, 24, 16);
        EditText wordInput = new EditText(this);
        wordInput.setHint("일본어 단어");
        EditText meaningInput = new EditText(this);
        meaningInput.setHint("한국어 뜻");
        android.widget.Spinner posInput = new android.widget.Spinner(this);
        String[] posValues = {"名詞", "動詞", "形容詞", "副詞", "その他"};
        posInput.setAdapter(new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"명사", "동사", "형용사", "부사", "기타"}));
        form.addView(wordInput); form.addView(posInput); form.addView(meaningInput);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("수동으로 단어 추가")
                .setView(form).setNegativeButton("취소", null)
                .setPositiveButton("저장", null).create();
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    String text = wordInput.getText().toString().trim();
                    String meaning = meaningInput.getText().toString().trim();
                    if (text.isEmpty()) { wordInput.setError("단어를 입력해주세요."); return; }
                    if (meaning.isEmpty()) { meaningInput.setError("뜻을 입력해주세요."); return; }
                    JapaneseWordSplitter.Word word = new JapaneseWordSplitter.Word(
                            text, posValues[posInput.getSelectedItemPosition()]);
                    word.meaning = meaning;
                    List<JapaneseWordSplitter.Word> words = new ArrayList<>();
                    words.add(word);
                    dialog.dismiss();
                    saveSelectedWords(words);
                }));
        dialog.show();
    }

    private void setBusy(boolean busy) {
        splitButton.setEnabled(!busy);
        findViewById(R.id.manualAddButton).setEnabled(!busy);
        selectWordbookButton.setEnabled(!busy);
    }

    private void updateWordbookLabel() {
        selectedWordbookText.setText(selectedWordbookId == -1
                ? "선택된 단어장 없음 · 저장 시 새 단어장 생성"
                : "선택된 단어장: " + selectedWordbookName);
    }

    // 단어장 선택
    private void showWordbookSelection() {
        setBusy(true);
        executor.execute(() -> {
            try {
                List<VocabularyDbHelper.Wordbook> books = dbHelper.getWordbooks();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setBusy(false);
                    String[] names = new String[books.size() + 1];
                    names[0] = "선택 안 함 (저장 시 새 단어장)";
                    int checked = 0;
                    for (int i = 0; i < books.size(); i++) {
                        names[i + 1] = books.get(i).name;
                        if (books.get(i).id == selectedWordbookId) checked = i + 1;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("단어장 선택")
                            .setSingleChoiceItems(names, checked, (dialog, which) -> {
                                if (which == 0) {
                                    selectedWordbookId = -1;
                                    selectedWordbookName = "";
                                } else {
                                    selectedWordbookId = books.get(which - 1).id;
                                    selectedWordbookName = books.get(which - 1).name;
                                }
                                updateWordbookLabel();
                                dialog.dismiss();
                                loadVocabulary();
                            })
                            .setNegativeButton("취소", null)
                            .show();
                });
            } catch (RuntimeException error) {
                showError("단어장 목록을 불러오지 못했습니다.", error);
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("hideWords", hideWords);
        outState.putBoolean("hideMeanings", hideMeanings);
        outState.putLong("selectedWordbookId", selectedWordbookId);
        outState.putString("selectedWordbookName", selectedWordbookName);
        super.onSaveInstanceState(outState);
    }

    private void editMeaning(List<JapaneseWordSplitter.Word> words,
                             String[] labels, AlertDialog parent) {
        String[] names = new String[words.size()];
        for (int i = 0; i < words.size(); i++) {
            names[i] = words.get(i).baseForm + " ["
                    + toKoreanPartOfSpeech(words.get(i).partOfSpeech) + "]";
        }
        new AlertDialog.Builder(this)
                .setTitle("뜻을 수정할 단어")
                .setItems(names, (listDialog, index) -> {
                    JapaneseWordSplitter.Word word = words.get(index);
                    EditText input = new EditText(this);
                    input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                            | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                    input.setHint("한국어 뜻 입력");
                    input.setText(word.meaning);
                    new AlertDialog.Builder(this)
                            .setTitle(word.baseForm + " 뜻 수정")
                            .setView(input)
                            .setNegativeButton("취소", null)
                            .setPositiveButton("적용", (editDialog, which) -> {
                                word.meaning = input.getText().toString().trim();
                                labels[index] = names[index] + "\n뜻 : "
                                        + (word.meaning.isEmpty() ? "뜻 없음" : word.meaning);
                                ((android.widget.BaseAdapter) parent.getListView()
                                        .getAdapter()).notifyDataSetChanged();
                            }).show();
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void showError(String message, RuntimeException error) {
        Log.e("Dictionary", message, error);
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            setBusy(false);
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

}
