package com.example.myapplication;

// Gerekli Android ve Firebase kütüphanelerinin içe aktarılması
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import com.google.firebase.database.*;
import java.util.*;

public class MainActivity extends AppCompatActivity {

    // --- Arayüz (UI) Bileşenlerinin Tanımlanması ---
    private RelativeLayout splashLayout, homeLayout, detailLayout, profileSetupLayout, statsLayout;
    private View addBookPage;
    private LinearLayout bookListContainer, statsContainer, shelfContainer;
    private EditText etTitle, etAuthor, etCategory, etTotalPages, etCurrentPage, searchEditText, etProfileName, etDetCurrentPage;
    private TextView tvStatBooks, tvStatPages, detTitle, tvWelcome, tvChartLabel;
    private ProgressBar mainReadingProgress;
    private RatingBar detRatingBar;
    private ImageView imgBookPreview, detImage, imgProfile, imgProfileSetup;
    private RadioGroup rgStatus;

    // --- Veri ve Durum Değişkenleri ---
    private Uri selectedImageUri = null, profileImageUri = null;
    private DatabaseReference mDatabase; // Firebase referansı
    private List<Book> allBooks = new ArrayList<>(); // Tüm kitapların listesi
    private Book selectedBookForDetail; // Detay sayfasında seçilen kitap
    private SharedPreferences prefs; // Küçük verileri (kullanıcı adı vb.) saklamak için

    // --- Kitap Modeli (Data Class) ---
    public static class Book {
        public String id, title, author, category, status, imageUri;
        public int totalPages, currentPage;
        public float rating;

        @Exclude public View cardView; // Bu alan Firebase'e kaydedilmez

        public Book() {} // Firebase için boş yapıcı metod gereklidir
        public Book(String id, String title, String author, String category, String status, String imageUri, int total, int current, float rating) {
            this.id = id; this.title = title; this.author = author; this.category = category;
            this.status = status; this.imageUri = imageUri; this.totalPages = total;
            this.currentPage = current; this.rating = rating;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Ayarlar ve Firebase bağlantısının başlatılması
        prefs = getSharedPreferences("UserPrefs", MODE_PRIVATE);
        mDatabase = FirebaseDatabase.getInstance("https://kitapligimapp-default-rtdb.europe-west1.firebasedatabase.app").getReference("Kitaplar");

        // Durum çubuğu rengini yeşil yapar (Lollipop ve üzeri için)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) getWindow().setStatusBarColor(Color.parseColor("#1B5E20"));

        initUI(); // Görünümleri bağla
        createNotificationChannel(); // Bildirim kanalını oluştur
        checkFirstRun(); // İlk açılış kontrolü (Profil var mı?)
        startSplash(); // Açılış ekranını başlat
        listenToFirebase(); // Veritabanındaki değişiklikleri dinle

        // Arama çubuğu için metin değişim dinleyicisi
        searchEditText.addTextChangedListener(new TextWatcher() {
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterBySearch(s.toString()); // Arama yapıldığında listeyi filtrele
            }
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable s) {}
        });

        // --- Buton Tıklama Olayları ---
        findViewById(R.id.btnSaveProfile).setOnClickListener(v -> saveProfile());
        findViewById(R.id.btnUpdateProgress).setOnClickListener(v -> updateBookProgress());
        findViewById(R.id.btnDeleteBook).setOnClickListener(v -> deleteSelectedBook());
        findViewById(R.id.btnSaveBook).setOnClickListener(v -> saveNewBookToFirebase());
        findViewById(R.id.btnCancel).setOnClickListener(v -> closeAddPage());
        findViewById(R.id.btnCloseDetail).setOnClickListener(v -> detailLayout.setVisibility(View.GONE));
        findViewById(R.id.fabShowAddPage).setOnClickListener(v -> {
            homeLayout.setVisibility(View.GONE);
            addBookPage.setVisibility(View.VISIBLE);
        });
        findViewById(R.id.btnOpenStats).setOnClickListener(v -> showStats());
        findViewById(R.id.btnCloseStats).setOnClickListener(v -> statsLayout.setVisibility(View.GONE));
        findViewById(R.id.btnSetReminder).setOnClickListener(v -> showTimePicker());
        imgProfileSetup.setOnClickListener(v -> pickImage(101));
        findViewById(R.id.btnSelectImage).setOnClickListener(v -> pickImage(100));
    }

    // Tüm XML bileşenlerini Java değişkenlerine bağlayan metod
    private void initUI() {
        splashLayout = findViewById(R.id.splashLayout); homeLayout = findViewById(R.id.homeLayout);
        addBookPage = findViewById(R.id.addBookPage); detailLayout = findViewById(R.id.detailLayout);
        profileSetupLayout = findViewById(R.id.profileSetupLayout); statsLayout = findViewById(R.id.statsLayout);
        bookListContainer = findViewById(R.id.bookListContainer); statsContainer = findViewById(R.id.statsContainer);
        shelfContainer = findViewById(R.id.shelfContainer); tvStatBooks = findViewById(R.id.tvStatBooks);
        tvStatPages = findViewById(R.id.tvStatPages); tvWelcome = findViewById(R.id.tvWelcome);
        tvChartLabel = findViewById(R.id.tvChartLabel); mainReadingProgress = findViewById(R.id.mainReadingProgress);
        searchEditText = findViewById(R.id.searchEditText); etProfileName = findViewById(R.id.etProfileName);
        imgProfile = findViewById(R.id.imgProfile); imgProfileSetup = findViewById(R.id.imgProfileSetup);
        detImage = findViewById(R.id.detImage); detTitle = findViewById(R.id.detTitle);
        detRatingBar = findViewById(R.id.detRatingBar); etDetCurrentPage = findViewById(R.id.etDetCurrentPage);
        etTitle = findViewById(R.id.etTitle); etAuthor = findViewById(R.id.etAuthor);
        etCategory = findViewById(R.id.etCategory); etTotalPages = findViewById(R.id.etTotalPages);
        etCurrentPage = findViewById(R.id.etCurrentPage); rgStatus = findViewById(R.id.rgStatus);
        imgBookPreview = findViewById(R.id.imgBookPreview);
    }

    // Firebase'den verileri çeken ve değişiklik olduğunda arayüzü güncelleyen metod
    private void listenToFirebase() {
        mDatabase.addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                bookListContainer.removeAllViews(); shelfContainer.removeAllViews(); allBooks.clear();
                int totalRead = 0, totalTarget = 0;

                for (DataSnapshot data : snapshot.getChildren()) {
                    Book book = data.getValue(Book.class);
                    if (book != null) {
                        allBooks.add(book);
                        shelfContainer.addView(createShelfItem(book), 0); // Üst rafa ekle
                        book.cardView = createBookCard(book); // Alt listeye ekle
                        bookListContainer.addView(book.cardView, 0);
                        totalRead += book.currentPage; totalTarget += book.totalPages;
                    }
                }
                updateStatsHeader(totalRead, totalTarget); // İstatistikleri güncelle
            }
            @Override public void onCancelled(DatabaseError error) {}
        });
    }

    // Üst kısımdaki yatay kitap rafı için her bir kitap görünümünü oluşturur
    private View createShelfItem(Book book) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL); item.setPadding(0, 0, 40, 0);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setLayoutParams(new LinearLayout.LayoutParams(300, -2));

        CardView card = new CardView(this);
        card.setRadius(20); card.setCardElevation(8);
        card.setLayoutParams(new LinearLayout.LayoutParams(260, 380));

        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (book.imageUri != null && !book.imageUri.isEmpty()) iv.setImageURI(Uri.parse(book.imageUri));
        else iv.setImageResource(android.R.drawable.ic_menu_gallery);

        card.addView(iv);
        TextView title = new TextView(this);
        title.setText(book.title); title.setTextSize(12); title.setGravity(Gravity.CENTER);
        title.setLines(1); title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, 10, 0, 0); title.setTypeface(null, Typeface.BOLD);

        item.addView(card); item.addView(title);
        item.setOnClickListener(v -> openDetail(book));
        return item;
    }

    // Alt kısımdaki dikey liste için kitap kartlarını oluşturur
    private View createBookCard(Book book) {
        CardView card = new CardView(this);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.setMargins(0, 0, 0, 30); card.setLayoutParams(cp); card.setRadius(30); card.setCardElevation(5);

        LinearLayout row = new LinearLayout(this);
        row.setPadding(25, 25, 25, 25); row.setGravity(Gravity.CENTER_VERTICAL);

        CardView imgWrap = new CardView(this);
        imgWrap.setRadius(15); imgWrap.setLayoutParams(new LinearLayout.LayoutParams(150, 220));
        ImageView iv = new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (book.imageUri != null && !book.imageUri.isEmpty()) iv.setImageURI(Uri.parse(book.imageUri));
        imgWrap.addView(iv);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL); info.setPadding(30, 0, 0, 0);
        TextView t = new TextView(this); t.setText(book.title); t.setTextSize(16); t.setTypeface(null, Typeface.BOLD);
        TextView a = new TextView(this); a.setText(book.author); a.setTextSize(13); a.setTextColor(Color.GRAY);

        info.addView(t); info.addView(a);
        row.addView(imgWrap); row.addView(info);
        card.addView(row);
        card.setOnClickListener(v -> openDetail(book));
        return card;
    }

    // Hatırlatıcı için saat seçiciyi açar
    private void showTimePicker() {
        Calendar c = Calendar.getInstance();
        new TimePickerDialog(this, (view, h, m) -> setAlarm(h, m), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show();
    }

    // Belirlenen saate AlarmManager ile bildirim kurar
    private void setAlarm(int h, int m) {
        Intent intent = new Intent(this, ReminderReceiver.class);
        PendingIntent pi = PendingIntent.getBroadcast(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m); cal.set(Calendar.SECOND, 0);

        if (cal.before(Calendar.getInstance())) cal.add(Calendar.DATE, 1);
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), AlarmManager.INTERVAL_DAY, pi);
        Toast.makeText(this, "Hatırlatıcı kuruldu!", Toast.LENGTH_SHORT).show();
    }

    // Android 8.0+ için bildirim kanalı oluşturur
    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel("book_remind", "Hatırlatıcı", NotificationManager.IMPORTANCE_DEFAULT);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    // Alarm zamanı geldiğinde bildirimi tetikleyen sınıf
    public static class ReminderReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            Notification n = new androidx.core.app.NotificationCompat.Builder(context, "book_remind")
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle("Okuma Vakti!")
                    .setContentText("Hadi biraz kitap okuyalım.")
                    .setAutoCancel(true).build();
            nm.notify(1, n);
        }
    }

    // Uygulama açılışındaki Splash ekranını 2 saniye sonra kapatır
    private void startSplash() {
        new Handler().postDelayed(() -> splashLayout.animate().alpha(0f).setDuration(500).withEndAction(() -> splashLayout.setVisibility(View.GONE)), 2000);
    }

    // Kullanıcının daha önce profil oluşturup oluşturmadığını kontrol eder
    private void checkFirstRun() {
        String name = prefs.getString("userName", "");
        if (name.isEmpty()) profileSetupLayout.setVisibility(View.VISIBLE);
        else {
            tvWelcome.setText("Hoş geldin, " + name);
            String img = prefs.getString("userImage", "");
            if(!img.isEmpty()) imgProfile.setImageURI(Uri.parse(img));
        }
    }

    // Kullanıcı adı ve profil resmini SharedPreferences'a kaydeder
    private void saveProfile() {
        String name = etProfileName.getText().toString(); if (name.isEmpty()) return;
        prefs.edit().putString("userName", name).apply();
        if (profileImageUri != null) prefs.edit().putString("userImage", profileImageUri.toString()).apply();
        recreate(); // Değişikliklerin yansıması için aktiviteyi yeniden başlat
    }

    // Bir kitaba tıklandığında detay sayfasını açar
    private void openDetail(Book book) {
        selectedBookForDetail = book; detTitle.setText(book.title); detRatingBar.setRating(book.rating);
        etDetCurrentPage.setText(String.valueOf(book.currentPage));
        if (book.imageUri != null && !book.imageUri.isEmpty()) detImage.setImageURI(Uri.parse(book.imageUri));
        detailLayout.setVisibility(View.VISIBLE);
    }

    // Kitabın okunan sayfa sayısını ve puanını günceller
    private void updateBookProgress() {
        try {
            int cur = Integer.parseInt(etDetCurrentPage.getText().toString());
            mDatabase.child(selectedBookForDetail.id).child("currentPage").setValue(cur);
            mDatabase.child(selectedBookForDetail.id).child("rating").setValue(detRatingBar.getRating());
            detailLayout.setVisibility(View.GONE);
        } catch (Exception e) {}
    }

    // Kitabı Firebase'den siler
    private void deleteSelectedBook() { mDatabase.child(selectedBookForDetail.id).removeValue(); detailLayout.setVisibility(View.GONE); }

    // Yeni kitap bilgilerini Firebase'e ekler
    private void saveNewBookToFirebase() {
        String title = etTitle.getText().toString(); if (title.isEmpty()) return;
        String id = mDatabase.push().getKey();
        int tot = etTotalPages.getText().toString().isEmpty() ? 0 : Integer.parseInt(etTotalPages.getText().toString());
        int cur = etCurrentPage.getText().toString().isEmpty() ? 0 : Integer.parseInt(etCurrentPage.getText().toString());

        Book b = new Book(id, title, etAuthor.getText().toString(), etCategory.getText().toString(), "Okuyorum",
                selectedImageUri != null ? selectedImageUri.toString() : "", tot, cur, 0);

        mDatabase.child(id).setValue(b);
        closeAddPage();
    }

    // Galeriden resim seçme işlemini başlatır
    private void pickImage(int code) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("image/*");
        startActivityForResult(i, code);
    }

    // Resim seçildikten sonra dönen sonucu işler
    @Override protected void onActivityResult(int req, int res, @Nullable Intent d) {
        super.onActivityResult(req, res, d);
        if (res == RESULT_OK && d != null) {
            Uri u = d.getData();
            // Kalıcı izin al (Uygulama kapansa da resme erişebilmek için)
            getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (req == 100) { selectedImageUri = u; imgBookPreview.setImageURI(u); }
            if (req == 101) { profileImageUri = u; imgProfileSetup.setImageURI(u); }
        }
    }

    // Kategorilere göre kitap sayılarını hesaplar ve gösterir
    private void showStats() {
        statsContainer.removeAllViews(); Map<String, Integer> map = new HashMap<>();
        for (Book b : allBooks) {
            String c = (b.category == null || b.category.isEmpty()) ? "Diğer" : b.category;
            map.put(c, map.getOrDefault(c, 0) + 1);
        }
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            TextView t = new TextView(this); t.setText(e.getKey() + ": " + e.getValue() + " Kitap");
            t.setTextSize(16); t.setPadding(0, 10, 0, 10); statsContainer.addView(t);
        }
        statsLayout.setVisibility(View.VISIBLE);
    }

    // Ana ekrandaki toplam kitap/sayfa ve ilerleme çubuğunu günceller
    private void updateStatsHeader(int r, int t) {
        tvStatBooks.setText("📚 " + allBooks.size() + " Kitap"); tvStatPages.setText("📖 " + r + " Sayfa");
        if (t > 0) {
            int p = (r * 100) / t;
            mainReadingProgress.setProgress(p);
            tvChartLabel.setText("Genel İlerleme: %" + p);
        }
    }

    // Arama kutusuna yazılan metne göre kitapları gizler veya gösterir
    private void filterBySearch(String q) {
        for (Book b : allBooks)
            if (b.cardView != null)
                b.cardView.setVisibility(b.title.toLowerCase().contains(q.toLowerCase()) ? View.VISIBLE : View.GONE);
    }

    // Kitap ekleme sayfasını kapatıp ana ekrana döner
    private void closeAddPage() { addBookPage.setVisibility(View.GONE); homeLayout.setVisibility(View.VISIBLE); }
}