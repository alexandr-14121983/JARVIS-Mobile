package ru.jarvis.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int BG=0xff0a1118, CARD=0xff14212c, USER=0xff214340, TEXT=0xffeef7f7, MUTED=0xffa4bac4, ACCENT=0xff62e5d2;
    private static final int PICK_LLM=11, PICK_VOICE=12, MIC_PERMISSION=13, PICK_GGUF=30;
    private int selectedModel=-1;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private ModelFiles files;
    private LocalEngine llm;
    private JSONArray history=new JSONArray();
    private String memory="", lessons="";
    private TextView status, modelIndicator;
    private int lastModel=-1;
    private LinearLayout messages;
    private ScrollView scroll;
    private EditText input;
    private Button send, mic, models;
    private TextToSpeech tts;
    private boolean ttsReady, speakReplies=true, busy=false, destroyed=false, active=false;
    private OfflineVoice recording;
    private int operation=0;
    private OfflineVoice wakeRec;
    private boolean wakeEnabled=false, wakePermission=false;
    private long speechUntil=0;
    private Button wakeButton;
    private final android.os.Handler wakeHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable wakeTick=new Runnable(){public void run(){
        if(destroyed)return;
        if(!active||!hasWindowFocus()||busy||!wakeEnabled||!files.hasVoice()||!input.getText().toString().trim().isEmpty()||
                checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED||
                SystemClock.elapsedRealtime()<speechUntil||(tts!=null&&tts.isSpeaking())) stopWake();
        else if(wakeRec==null && input.getText().toString().trim().isEmpty()) startWake();
        wakeHandler.postDelayed(this,500);
    }};
    private void stopWake(){if(wakeRec!=null)wakeRec.stop=true;}
    private void toggleWake(){
        if(wakeEnabled){wakeEnabled=false;stopWake();wakeButton.setText("Джарвис: выкл");readyStatus();return;}
        if(!files.hasVoice()){sayStatus("Сначала импортируйте Vosk RU в Моделях");return;}
        if(!files.hasAny()){sayStatus("Сначала импортируйте Qwen");return;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            wakePermission=true;requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC_PERMISSION);return;
        }
        wakeEnabled=true;wakeButton.setText("Джарвис: вкл");sayStatus("Включено ожидание слова Джарвис");
    }
    private void startWake(){
        final OfflineVoice rec=new OfflineVoice();wakeRec=rec;
        sayStatus("Загрузка голосового ожидания…");
        worker.execute(()->{
            try{
                String q=rec.listen(files.voice(),msg->runOnUiThread(()->{
                    if(!destroyed&&wakeRec==rec&&!rec.stop&&!busy)sayStatus(msg);
                }),true);
                runOnUiThread(()->{
                    if(destroyed||wakeRec!=rec)return;wakeRec=null;
                    if(!rec.stop&&wakeEnabled&&active&&hasWindowFocus()&&!busy&&!q.isEmpty()){
                        if(input.getText().toString().trim().isEmpty()){input.setText(q);submit();}
                        else sayStatus("Команда пропущена: в поле ввода уже есть текст");
                    }
                });
            }catch(Throwable e){runOnUiThread(()->{
                if(destroyed||wakeRec!=rec)return;wakeRec=null;
                if(!rec.stop){wakeEnabled=false;wakeButton.setText("Джарвис: выкл");sayStatus("Ошибка голосового ожидания: "+error(e));}
            });}
        });
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        // Set these before any JNA or Vosk class is initialized.
        String nativeDir=getApplicationInfo().nativeLibraryDir;
        System.setProperty("jna.boot.library.path",nativeDir);
        System.setProperty("jna.library.path",nativeDir);
        prefs=getSharedPreferences("jarvis_private",MODE_PRIVATE);
        files=new ModelFiles(this); llm=new LocalEngine(this);
        selectedModel=prefs.getInt("selected_model",-1);memory=prefs.getString("memory",""); lessons=prefs.getString("lessons",""); speakReplies=prefs.getBoolean("speak",true);
        try{history=new JSONArray(prefs.getString("history","[]"));}catch(Exception ignored){}
        makeUI(); render(); readyStatus(); wakeHandler.post(wakeTick);
        tts=new TextToSpeech(getApplicationContext(), result -> runOnUiThread(() -> initVoice(result)));
    }
    private void initVoice(int result) {
        if(destroyed || tts==null || result!=TextToSpeech.SUCCESS)return;
        try {
            Set<Voice> voices=tts.getVoices(); Voice chosen=null;
            if(voices!=null)for(Voice v:voices)if(v!=null && v.getLocale()!=null && "ru".equals(v.getLocale().getLanguage()) && !v.isNetworkConnectionRequired()) {
                if(chosen==null || v.getQuality()>chosen.getQuality()) chosen=v;
            }
            ttsReady=chosen!=null && tts.setVoice(chosen)==TextToSpeech.SUCCESS;
            if(ttsReady){tts.setSpeechRate(1.0f);tts.setPitch(0.94f);}
        }catch(Exception ignored){ttsReady=false;}
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView label(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private Button button(String text){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(ACCENT);b.setTextSize(13);b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(44));b.setMinimumHeight(dp(44));b.setPadding(dp(9),0,dp(9),0);b.setBackgroundTintList(ColorStateList.valueOf(CARD));return b;}
    private void makeUI(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(14),dp(12),dp(14),dp(10));root.setBackgroundColor(BG);
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout brand=new LinearLayout(this);brand.setOrientation(LinearLayout.VERTICAL);
        TextView title=label("J A R V I S",25,ACCENT);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);brand.addView(title);
        TextView sub=label("MOBILE  /  LOCAL AI  /  0.3.2",10,MUTED);brand.addView(sub);
        modelIndicator=label("",11,MUTED);brand.addView(modelIndicator);refreshModelIndicator();
        bar.addView(brand,new LinearLayout.LayoutParams(0,-2,1));models=button("Модели  ⚙");bar.addView(models);models.setOnClickListener(v->settings());root.addView(bar);
        status=label("",13,MUTED);status.setPadding(dp(10),dp(9),dp(10),dp(9));status.setBackground(shape(CARD,12));
        LinearLayout.LayoutParams st=new LinearLayout.LayoutParams(-1,-2);st.setMargins(0,dp(12),0,dp(8));root.addView(status,st);
        scroll=new ScrollView(this);scroll.setFillViewport(true);messages=new LinearLayout(this);messages.setOrientation(LinearLayout.VERTICAL);scroll.addView(messages,new ScrollView.LayoutParams(-1,-2));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER_VERTICAL);
        Button mem=button("Память");Button lessonBtn=button("Уроки");Button clear=button("Новый чат");Button mute=button("Голос: "+(speakReplies?"вкл":"выкл"));
        controls.addView(mem,new LinearLayout.LayoutParams(0,-2,1));controls.addView(lessonBtn,new LinearLayout.LayoutParams(0,-2,1));lessonBtn.setOnClickListener(v->{if(!busy)editLessons();});controls.addView(clear,new LinearLayout.LayoutParams(0,-2,1));controls.addView(mute,new LinearLayout.LayoutParams(0,-2,1));root.addView(controls);
        wakeButton=button("Джарвис: выкл");root.addView(wakeButton,new LinearLayout.LayoutParams(-1,-2));wakeButton.setOnClickListener(v->toggleWake());
        mem.setOnClickListener(v->{if(!busy)editMemory();});clear.setOnClickListener(v->{if(!busy)confirmClear();});mute.setOnClickListener(v->{speakReplies=!speakReplies;prefs.edit().putBoolean("speak",speakReplies).apply();mute.setText("Голос: "+(speakReplies?"вкл":"выкл"));if(!speakReplies&&tts!=null)tts.stop();});
        LinearLayout compose=new LinearLayout(this);compose.setGravity(Gravity.BOTTOM);input=new EditText(this);input.setTextColor(TEXT);input.setHintTextColor(MUTED);input.setTextSize(16);input.setHint("Спроси Джарвиса…");input.setMinLines(1);input.setMaxLines(5);input.setPadding(dp(12),dp(10),dp(12),dp(10));input.setBackground(shape(CARD,16));
        compose.addView(input,new LinearLayout.LayoutParams(0,-2,1));mic=button("Микр.");send=button("➤");send.setContentDescription("Отправить");compose.addView(mic,new LinearLayout.LayoutParams(dp(65),dp(52)));compose.addView(send,new LinearLayout.LayoutParams(dp(49),dp(52)));root.addView(compose);
        mic.setOnClickListener(v->microphone());send.setOnClickListener(v->submit());setContentView(root);
    }
    private void setBusy(boolean b){busy=b;if(b)stopWake();wakeButton.setEnabled(!b);models.setEnabled(!b);send.setEnabled(!b);input.setEnabled(!b);mic.setEnabled(!b||recording!=null);if(!b)mic.setText("Микр.");}
    private void refreshModelIndicator(){if(modelIndicator==null)return;String name=lastModel>=0?ModelCatalog.ALL[lastModel].label:selectedModel>=0&&selectedModel<ModelCatalog.ALL.length?ModelCatalog.ALL[selectedModel].label:"Авто";modelIndicator.setText("ИИ: "+name);}
    private void readyStatus(){refreshModelIndicator();int count=0;for(int i=0;i<ModelCatalog.ALL.length;i++)if(files.model(i).isFile())count++;status.setText("ЛОКАЛЬНО  •  Модели: "+count+"/5  •  Речь: "+(files.hasVoice()?"установлена":"нет модели"));}
    private void sayStatus(String s){status.setText(s);}
    private void update(int op,String s){runOnUiThread(()->{if(!destroyed&&op==operation)sayStatus(s);});}
    private void bubble(String role,String text){
        boolean user="user".equals(role);LinearLayout outer=new LinearLayout(this);outer.setOrientation(LinearLayout.VERTICAL);outer.setPadding(dp(13),dp(10),dp(13),dp(12));outer.setBackground(shape(user?USER:CARD,17));
        TextView author=label(user?"ВЫ":"JARVIS",11,user?0xffb9e8e0:ACCENT);author.setTypeface(Typeface.DEFAULT,Typeface.BOLD);outer.addView(author);
        TextView body=label(text,16,TEXT);body.setTextIsSelectable(true);body.setPadding(0,dp(5),0,0);outer.addView(body);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(user?dp(30):0,dp(6),user?0:dp(22),dp(4));messages.addView(outer,lp);
        scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
    }
    private void render(){messages.removeAllViews();if(history.length()==0)bubble("assistant","Система JARVIS Mobile готова к настройке. Открой «Модели», установи Qwen и модель речи. После этого можешь общаться со мной без интернета.");for(int i=0;i<history.length();i++){JSONObject o=history.optJSONObject(i);if(o!=null)bubble(o.optString("role"),o.optString("text"));}}
    private void storeTurn(String q,String a){try{history.put(new JSONObject().put("role","user").put("text",q));history.put(new JSONObject().put("role","assistant").put("text",a));while(history.length()>160){history.remove(0);history.remove(0);}prefs.edit().putString("history",history.toString()).apply();}catch(Exception ignored){}}
    private void editMemory(){stopWake();EditText e=new EditText(this);e.setText(memory);e.setHint("Правила, предпочтения, факты, короткие примеры кода…");e.setMinLines(3);e.setMaxLines(7);e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(600)});new AlertDialog.Builder(this).setTitle("Локальная память").setMessage("Добавьте правила программирования или короткие проверенные примеры. Заметки передаются модели в контексте, но не изменяют её веса. Они остаются только на телефоне.").setView(e).setPositiveButton("Сохранить",(d,w)->{memory=e.getText().toString().trim();prefs.edit().putString("memory",memory).apply();}).setNegativeButton("Отмена",null).show();}
    private void editLessons(){
        stopWake();
        EditText e=new EditText(this);e.setText(lessons);e.setHint("Python: сумма двух чисел\nprint(2+3)\n---\nJava: сумма двух чисел\nSystem.out.println(2+3);");
        e.setMinLines(5);e.setMaxLines(12);e.setGravity(Gravity.TOP);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setTypeface(Typeface.MONOSPACE);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12000)});
        new AlertDialog.Builder(this).setTitle("Уроки программирования")
            .setMessage("Сохраняйте короткие проверенные задачи и решения (до 900 символов на пример), разделяя их отдельной строкой --- . По совпадению слов JARVIS подберёт один пример, если он помещается в контекст модели. Это справочник, не переобучение нейросети.")
            .setView(e).setPositiveButton("Сохранить",(d,w)->{lessons=e.getText().toString();prefs.edit().putString("lessons",lessons).apply();})
            .setNegativeButton("Отмена",null).show();
    }
    private void confirmClear(){stopWake();new AlertDialog.Builder(this).setTitle("Новый чат?").setMessage("История сообщений будет удалена. Заметки в памяти сохранятся.").setPositiveButton("Удалить",(d,w)->{history=new JSONArray();prefs.edit().remove("history").apply();render();readyStatus();}).setNegativeButton("Отмена",null).show();}
    private void settings(){
        if(busy)return;stopWake();
        String[] options={"Нейросети: скачать / импортировать","Выбрать активную нейросеть","Скачать Vosk RU (~45 МБ)","Импортировать Vosk (.zip)","Проверить локальный голос Android","Выгрузить нейросеть из памяти","Диагностика Vosk / JNA","Проверить программирование"};
        new AlertDialog.Builder(this).setTitle("Модели").setItems(options,(d,i)->{switch(i){
            case 0:catalog();break;case 1:chooseModel();break;
            case 2:browser(ModelFiles.VOICE_URL);break;case 3:pick(PICK_VOICE);break;
            case 4:if(ttsReady)speak("Привет. Локальный голос Джарвиса готов.",true);else new AlertDialog.Builder(this).setTitle("Нет локального русского голоса").setMessage("Установите русский голос в настройках синтеза речи Android. После установки перезапустите JARVIS.").setPositiveButton("Настройки",(a,w)->{try{startActivity(new Intent("com.android.settings.TTS_SETTINGS"));}catch(Exception ex){startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));}}).setNegativeButton("Закрыть",null).show();break;
            case 5:unload();break;case 6:voiceDiagnostics();break;case 7:codeTest();break;
        }}).setNegativeButton("Закрыть",null).show();
    }
    private void codeTest(){
        int coder=ModelCatalog.choose(files,selectedModel,"Напиши код на Python");
        if(coder<0){sayStatus("Установите хотя бы одну модель");return;}
        if(coder==0||coder==4){
            new AlertDialog.Builder(this).setTitle("Проверка кода")
                .setMessage("Сейчас будет использована "+ModelCatalog.ALL[coder].label+". Для программирования лучше установить Coder 3B и выбрать его или режим Авто.")
                .setPositiveButton("Тест",(d,w)->{input.setText("Напиши функцию Python, которая принимает два числа и возвращает их сумму. Покажи код и пример вызова.");submit();})
                .setNegativeButton("Модели",(d,w)->catalog()).show();
        }else{input.setText("Напиши функцию Python, которая принимает два числа и возвращает их сумму. Покажи код и пример вызова.");submit();}
    }
    private void voiceDiagnostics(){
        if(busy)return;
        final int op=++operation;setBusy(true);sayStatus("Проверка библиотек…");
        worker.execute(()->{
            StringBuilder report=new StringBuilder();
            report.append("ABI: ").append(java.util.Arrays.toString(android.os.Build.SUPPORTED_ABIS)).append("\n");
            String dir=getApplicationInfo().nativeLibraryDir;
            try(java.util.zip.ZipFile z=new java.util.zip.ZipFile(getApplicationInfo().sourceDir)){
                for(String name:new String[]{"libjnidispatch.so","libvosk.so"}){
                    boolean inApk=z.getEntry("lib/arm64-v8a/"+name)!=null;
                    report.append(name).append(": APK ").append(inApk?"OK":"нет").append(", nativeDir ").append(new java.io.File(dir,name).isFile()?"OK":"нет").append("\n");
                }
            }catch(Exception e){report.append("APK: ").append(error(e)).append("\n");}
            try{OfflineVoice.checkLibraries();report.append("Загрузка JNA / Vosk: OK\n");}catch(Throwable e){report.append("Загрузка: ").append(error(e)).append("\n");}
            report.append("Модель Vosk: ").append(files.hasVoice()?"установлена":"нет");
            final String result=report.toString();
            runOnUiThread(()->{if(destroyed||op!=operation)return;setBusy(false);sayStatus("Диагностика завершена");new AlertDialog.Builder(this).setTitle("Vosk / JNA").setMessage(result).setPositiveButton("OK",null).setNeutralButton("Копировать",(d,w)->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("JARVIS diagnostic",result));}).show();});
        });
    }
    private void catalog(){
        String[] labels=new String[ModelCatalog.ALL.length];
        for(int i=0;i<labels.length;i++)labels[i]=ModelCatalog.ALL[i].label+(files.model(i).isFile()?"  ✓":"  • нет");
        new AlertDialog.Builder(this).setTitle("Локальные нейросети").setItems(labels,(d,id)->{
            ModelCatalog.Entry e=ModelCatalog.ALL[id];
            new AlertDialog.Builder(this).setTitle(e.label+"\n"+e.name)
                .setItems(new String[]{"Скачать в браузере","Импортировать файл","Удалить установленную копию"},(a,k)->{
                    if(k==0)browser(e.url);else if(k==1)pick(id==0?PICK_LLM:PICK_GGUF+id);
                    else new AlertDialog.Builder(this).setTitle("Удалить модель?").setPositiveButton("Удалить",(x,y)->removeModel(id)).setNegativeButton("Отмена",null).show();
                }).setNegativeButton("Закрыть",null).show();
        }).setNegativeButton("Закрыть",null).show();
    }
    private void chooseModel(){
        String[] labels=new String[ModelCatalog.ALL.length+1];labels[0]="Авто (Coder 3B для кода, Qwen3 4B для общения)";
        for(int i=0;i<ModelCatalog.ALL.length;i++)labels[i+1]=ModelCatalog.ALL[i].label+(files.model(i).isFile()?"  ✓":"  • нет");
        new AlertDialog.Builder(this).setTitle("Активная нейросеть").setSingleChoiceItems(labels,selectedModel>=0&&selectedModel<ModelCatalog.ALL.length?selectedModel+1:0,(d,which)->{
            int id=which-1;
            if(id>=0&&!files.model(id).isFile()){sayStatus("Сначала импортируйте эту модель");d.dismiss();return;}
            selectedModel=id;lastModel=-1;refreshModelIndicator();prefs.edit().putInt("selected_model",id).apply();
            d.dismiss();sayStatus(id<0?"Автоматический выбор":ModelCatalog.ALL[id].label);
        }).setNegativeButton("Закрыть",null).show();
    }
    private void removeModel(int id){
        if(busy)return;int op=++operation;setBusy(true);worker.execute(()->{
            try{llm.close();java.io.File f=files.model(id);if(f.exists()&&!f.delete())throw new java.io.IOException("Не удалось удалить модель");
                runOnUiThread(()->{if(destroyed)return;if(lastModel==id)lastModel=-1;if(selectedModel==id){selectedModel=-1;prefs.edit().putInt("selected_model",-1).apply();}setBusy(false);readyStatus();});
            }catch(Throwable e){failed(op,e);}
        });
    }
    private void browser(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){sayStatus("Не удалось открыть браузер");}}
    private void pick(int code){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);try{startActivityForResult(i,code);}catch(Exception e){sayStatus("Нет файлового менеджера");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null||busy)return;int modelId=request==PICK_LLM?0:request-PICK_GGUF;if(request!=PICK_VOICE&&(modelId<0||modelId>=ModelCatalog.ALL.length))return;Uri uri=data.getData();boolean isLlm=request!=PICK_VOICE;int op=++operation;setBusy(true);sayStatus("Импорт модели…");worker.execute(()->{try{if(isLlm){llm.close();files.importModel(modelId,uri,s->update(op,s));}else files.importVoice(uri,s->update(op,s));runOnUiThread(()->{if(destroyed)return;setBusy(false);readyStatus();Toast.makeText(this,"Модель установлена",Toast.LENGTH_SHORT).show();});}catch(Throwable e){failed(op,e);}});}
    private void unload(){int op=++operation;setBusy(true);worker.execute(()->{try{llm.close();runOnUiThread(()->{if(!destroyed){setBusy(false);sayStatus("ИИ выгружен. Загрузится при следующем запросе.");}});}catch(Throwable e){failed(op,e);}});}
    private String error(Throwable e){StringBuilder b=new StringBuilder();Throwable x=e;for(int i=0;x!=null&&i<4;i++,x=x.getCause()){if(i>0)b.append(" ← ");b.append(x.getClass().getSimpleName());if(x.getMessage()!=null)b.append(": ").append(x.getMessage());}return b.toString();}
    private void failed(int op,Throwable e){runOnUiThread(()->{if(destroyed||op!=operation)return;recording=null;setBusy(false);sayStatus("Ошибка: "+error(e));});}
    private void submit(){if(busy)return;String q=input.getText().toString().trim();if(q.isEmpty())return;if(!files.hasAny()){sayStatus("Сначала импортируйте Qwen в разделе «Модели»");return;}if(q.length()>3000){sayStatus("Сократите запрос до 3000 символов");return;}
        if(tts!=null)tts.stop();input.setText("");((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);bubble("user",q);int op=++operation;setBusy(true);sayStatus("Загрузка локального ИИ…");final JSONArray snapshot=history;final String notes=memory;final String examples=lessons;final int chosen=ModelCatalog.choose(files,selectedModel,q);lastModel=chosen;refreshModelIndicator();
        worker.execute(()->{try{long start=SystemClock.elapsedRealtime();if(chosen<0)throw new IllegalStateException("Нет установленной модели");llm.load(files.model(chosen));update(op,"JARVIS думает…  •  "+ModelCatalog.ALL[chosen].label);String answer=llm.answer(snapshot,notes,examples,q);double secs=(SystemClock.elapsedRealtime()-start)/1000.0;runOnUiThread(()->{if(destroyed||op!=operation)return;storeTurn(q,answer);bubble("assistant",answer);setBusy(false);sayStatus(String.format(Locale.US,"ЛОКАЛЬНО  •  %.1f с  •  %s",secs,ModelCatalog.ALL[chosen].label));if(active)speak(answer,false);});}catch(Throwable e){try{llm.close();}catch(Throwable ignored){}runOnUiThread(()->{if(destroyed||op!=operation)return;setBusy(false);render();input.setText(q);sayStatus("Ошибка ИИ: "+error(e));});}});
    }
    private void speak(String text,boolean force){if(!force&&!speakReplies)return;if(!ttsReady||tts==null){sayStatus("Нет русского офлайн-голоса. Модели → Проверить локальный голос Android");return;}String clean=text.replace("**","").replace("`","");int max=TextToSpeech.getMaxSpeechInputLength();if(clean.length()>max)clean=clean.substring(0,max);stopWake();speechUntil=SystemClock.elapsedRealtime()+1200;int result=tts.speak(clean,TextToSpeech.QUEUE_FLUSH,null,"jarvis-"+SystemClock.elapsedRealtime());if(result==TextToSpeech.ERROR)sayStatus("Ошибка озвучки: проверьте русский офлайн-голос в Моделях");}
    private void microphone(){if(recording!=null){recording.stop=true;mic.setText("…");mic.setEnabled(false);return;}if(busy)return;if(!files.hasVoice()){sayStatus("Установите Vosk RU в разделе «Модели»");return;}if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC_PERMISSION);return;}startMic();}
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==MIC_PERMISSION){boolean wake=wakePermission;wakePermission=false;if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED&&!busy){if(wake)toggleWake();else if(active)startMic();}else sayStatus("Микрофон не разрешён");}}
    private void startMic(){stopWake();if(tts!=null)tts.stop();final OfflineVoice rec=new OfflineVoice();recording=rec;int op=++operation;setBusy(true);mic.setText("Стоп");sayStatus("Загрузка Vosk…");worker.execute(()->{try{String q=rec.listen(files.voice(),s->update(op,"МИКРОФОН  •  "+s));runOnUiThread(()->{if(destroyed||op!=operation)return;recording=null;setBusy(false);if(q.isEmpty()){sayStatus("Речь не распознана. Попробуйте ещё раз.");return;}input.setText(q);input.setSelection(input.length());sayStatus("Распознано локально. Можно исправить текст или отправить.");});}catch(Throwable e){failed(op,e);}});}
    @Override protected void onResume(){super.onResume();active=true;}
    @Override protected void onPause(){super.onPause();active=false;stopWake();if(recording!=null)recording.stop=true;if(tts!=null)tts.stop();}
    @Override protected void onDestroy(){destroyed=true;wakeHandler.removeCallbacks(wakeTick);stopWake();operation++;if(recording!=null)recording.stop=true;if(tts!=null){tts.stop();tts.shutdown();}worker.execute(()->{try{llm.close();}catch(Throwable ignored){}});worker.shutdown();super.onDestroy();}
}
