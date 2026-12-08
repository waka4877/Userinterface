package com.example.interfaceuser;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;

import androidx.fragment.app.Fragment;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MyVocaFragment extends Fragment {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private VocabularyDbHelper db;
    private View root;
    private EditText search;
    private ListView list;
    private List<VocabularyDbHelper.Wordbook> books = new ArrayList<>();
    private final List<VocabularyDbHelper.Wordbook> visibleBooks = new ArrayList<>();

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
        root = inflater.inflate(R.layout.fragment_my_voca, container, false);
        db = new VocabularyDbHelper(requireContext());
        search = root.findViewById(R.id.searchBooks);
        list = root.findViewById(R.id.bookList);
        root.findViewById(R.id.createBook).setOnClickListener(v -> new AlertDialog.Builder(requireContext())
                .setTitle("단어장 생성").setItems(new String[]{"수동 추가", "문장으로 추가"},
                        (dialog, index) -> openBook(null, index == 0 ? "manual" : "sentence"))
                .setNegativeButton("취소", null).show());
        root.findViewById(R.id.pasteBook).setOnClickListener(v -> openBook(null, "sentence"));
        root.findViewById(R.id.mergeBooks).setOnClickListener(v -> selectMergeBooks());
        list.setOnItemClickListener((parent, view, position, id) -> openBook(visibleBooks.get(position), "view"));
        list.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                final VocabularyDbHelper.Wordbook book = visibleBooks.get(position);
                new AlertDialog.Builder(requireContext())
                        .setTitle("단어장 삭제")
                        .setMessage("'" + book.name + "' 단어장과 안의 단어가 모두 삭제됩니다. 삭제할까요?")
                        .setNegativeButton("취소", null)
                        .setPositiveButton("삭제", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                deleteBook(book);
                            }
                        })
                        .show();
                return true;
            }
        });
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { renderBooks(); }
            public void afterTextChanged(Editable s) { }
        });
        return root;
    }

    @Override public void onResume() { super.onResume(); loadBooks(); }

    private void openBook(VocabularyDbHelper.Wordbook book, String mode) {
        Intent intent = new Intent(requireContext(), "view".equals(mode) ? StudyActivity.class : WordbookActivity.class);
        intent.putExtra("mode", mode);
        if (book != null) {
            intent.putExtra("bookId", book.id);
            intent.putExtra("bookName", book.name);
        }
        startActivity(intent);
    }

    private void loadBooks() {
        View current = root;
        if (current == null) return;
        executor.execute(() -> {
            try {
                List<VocabularyDbHelper.Wordbook> result = db.getWordbooks();
                current.post(() -> {
                    if (!isAdded() || root != current) return;
                    books = result;
                    renderBooks();
                });
            } catch (RuntimeException error) { message(current, "단어장을 불러오지 못했습니다."); }
        });
    }

    private void renderBooks() {
        visibleBooks.clear();
        List<String> labels = new ArrayList<>();
        String query = search.getText().toString().trim();
        for (VocabularyDbHelper.Wordbook book : books) {
            if (book.name.contains(query)) { visibleBooks.add(book); labels.add(book.name); }
        }
        list.setAdapter(new ArrayAdapter<>(requireContext(), R.layout.row_wordbook, labels));
    }

    private void selectMergeBooks() {
        if (books.size() < 2) { message(root, "합칠 단어장이 두 개 이상 필요합니다."); return; }
        List<VocabularyDbHelper.Wordbook> candidates = new ArrayList<>(books);
        String[] names = new String[candidates.size()];
        boolean[] checked = new boolean[candidates.size()];
        for (int i = 0; i < names.length; i++) names[i] = candidates.get(i).name;
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle("합칠 단어장 선택")
                .setMultiChoiceItems(names, checked, (d, index, value) -> checked[index] = value)
                .setNegativeButton("취소", null).setPositiveButton("다음", null).create();
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<Long> ids = new ArrayList<>();
            for (int i = 0; i < checked.length; i++) if (checked[i]) ids.add(candidates.get(i).id);
            if (ids.size() < 2) { message(root, "두 개 이상 선택해주세요."); return; }
            dialog.dismiss();
            EditText title = new EditText(requireContext());
            title.setHint("새 단어장 이름");
            AlertDialog naming = new AlertDialog.Builder(requireContext()).setTitle("합친 단어장 이름")
                    .setMessage("합치면 선택한 원본 단어장은 삭제됩니다. 같은 단어의 서로 다른 뜻은 함께 저장됩니다.")
                    .setView(title).setNegativeButton("취소", null).setPositiveButton("합치기", null).create();
            naming.setOnShowListener(ignored -> naming.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                String name = title.getText().toString().trim();
                if (name.isEmpty()) { title.setError("이름을 입력해주세요."); return; }
                naming.dismiss();
                View current = root;
                current.findViewById(R.id.mergeBooks).setEnabled(false);
                executor.execute(() -> {
                    try {
                        VocabularyDbHelper.SaveResult result = db.mergeBooks(ids, name);
                        current.post(() -> {
                            if (!isAdded() || root != current) return;
                            current.findViewById(R.id.mergeBooks).setEnabled(true);
                            loadBooks();
                            openBook(result.wordbook, "view");
                        });
                    } catch (RuntimeException error) {
                        current.post(() -> {
                            if (root == current) current.findViewById(R.id.mergeBooks).setEnabled(true);
                        });
                        message(current, "단어장 합치기에 실패했습니다.");
                    }
                });
            }));
            naming.show();
        }));
        dialog.show();
    }

    private void deleteBook(final VocabularyDbHelper.Wordbook book) {
        final View current = root;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                boolean ok;
                try {
                    ok = db.deleteWordbook(book.id);
                } catch (RuntimeException e) {
                    ok = false;
                }
                final boolean result = ok;
                current.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!isAdded() || root != current) {
                            return;
                        }
                        if (result) {
                            Toast.makeText(requireContext(), "단어장을 삭제했습니다.", Toast.LENGTH_SHORT).show();
                            loadBooks();
                        } else {
                            Toast.makeText(requireContext(), "삭제에 실패했습니다.", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        });
    }

    private void message(View current, String text) {
        if (current != null) current.post(() -> {
            if (isAdded() && root == current) Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show();
        });
    }
    @Override public void onDestroyView() { root = null; super.onDestroyView(); }
    @Override public void onDestroy() {
        executor.execute(() -> { if (db != null) db.close(); });
        executor.shutdown(); super.onDestroy();
    }
}
