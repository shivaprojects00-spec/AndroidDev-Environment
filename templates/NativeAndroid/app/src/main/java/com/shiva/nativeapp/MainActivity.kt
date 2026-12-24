package com.shiva.nativeapp

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private val Ink=Color(0xFF08111F)
private val DarkPanel=Color(0xFF111F32)
private val DarkCard=Color(0xFF192B43)
private val WhiteText=Color(0xFFF4F7FC)
private val GreyText=Color(0xFFA5B4C8)
private val Mint=Color(0xFF67E8C2)
class MainActivity:ComponentActivity(){override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{Hub(getSharedPreferences("shiva_rebuild",Context.MODE_PRIVATE))}}}
private data class Task(val id:Long,val title:String,val done:Boolean)

@Composable private fun Hub(p:android.content.SharedPreferences){
 var tab by remember{mutableStateOf("Home")};var app by remember{mutableStateOf("")}
 var dark by remember{mutableStateOf(p.getBoolean("dark_mode",true))}
 var accentId by remember{mutableIntStateOf(p.getInt("accent",0))}
 var notify by remember{mutableStateOf(p.getBoolean("notifications",true))}
 var note by remember{mutableStateOf(p.getString("note","")?:"")};var noteSaved by remember{mutableStateOf(false)}
 var taskText by remember{mutableStateOf("")};var tasks by remember{mutableStateOf(readTasks(p))}
 var n1 by remember{mutableStateOf("")};var n2 by remember{mutableStateOf("")}
 var result by remember{mutableStateOf("Your result will appear here")};var history by remember{mutableStateOf(readHistory(p))}
 val accents=listOf(Color(0xFF66AFFF),Color(0xFFB69CFF),Color(0xFF5ED6AE));val accent=accents[accentId.coerceIn(0,2)]
 val bg=if(dark)Ink else Color(0xFFF2F5FA);val panel=if(dark)DarkPanel else Color.White
 val card=if(dark)DarkCard else Color(0xFFE8EEF6);val fg=if(dark)WhiteText else Color(0xFF142238);val muted=if(dark)GreyText else Color(0xFF526176)
 MaterialTheme(colorScheme=if(dark)darkColorScheme(primary=accent,background=bg,surface=panel)else lightColorScheme(primary=accent,background=bg,surface=panel)){
 Scaffold(containerColor=bg,bottomBar={NavigationBar(containerColor=panel){listOf("Home","Apps","Tools","Settings").forEach{t->NavigationBarItem(selected=tab==t&&app.isEmpty(),onClick={tab=t;app=""},icon={Text(when(t){"Home"->"⌂";"Apps"->"▦";"Tools"->"⌘";else->"⚙"})},label={Text(t,fontSize=10.sp)})}}}){pad->
 Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(18.dp)){
 Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("SHIVA REBUILD",color=accent,fontSize=11.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=2.sp);Text(if(app.isEmpty())"Personal Control Hub" else app,color=fg,fontSize=23.sp,fontWeight=FontWeight.Bold)};Surface(color=card,shape=CircleShape){Text("SR",color=accent,fontWeight=FontWeight.Bold,modifier=Modifier.padding(13.dp))}}
 Spacer(Modifier.height(22.dp))
 when{
 app=="Notes"->{Head("MY NOTES","Saved privately on this device",fg,muted,accent);OutlinedTextField(note,{note=it;noteSaved=false},modifier=Modifier.fillMaxWidth().height(210.dp),label={Text("Your note")},placeholder={Text("Write anything you want to keep...")});Spacer(Modifier.height(12.dp));Button(onClick={p.edit().putString("note",note).apply();noteSaved=true},modifier=Modifier.fillMaxWidth()){Text("Save note")};if(noteSaved)Text("✓ Saved on this device",color=Mint,modifier=Modifier.padding(top=10.dp));Text("Your note remains saved after closing the app.",color=muted,fontSize=11.sp);Back{app="";tab="Apps"}}
 app=="Calculator"->{Head("SMART CALCULATOR","Calculate and keep a history",fg,muted,accent);OutlinedTextField(n1,{n1=it},label={Text("First number")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth());Spacer(Modifier.height(8.dp));OutlinedTextField(n2,{n2=it},label={Text("Second number")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth());Spacer(Modifier.height(12.dp));Surface(color=card,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()){Text(result,color=Mint,fontSize=19.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(16.dp))};Spacer(Modifier.height(12.dp))
 listOf("＋" to "+","−" to "-","×" to "*","÷" to "/", "%" to "%").chunked(3).forEach{group->Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){group.forEach{(label,op)->Button(onClick={val a=n1.toDoubleOrNull();val b=n2.toDoubleOrNull();val v=if(a==null||b==null)null else when(op){"+"->a+b;"-"->a-b;"*"->a*b;"/"->if(b==0.0)null else a/b;else->if(b==0.0)null else a%b};val text=when{a==null||b==null->"Enter two valid numbers";(op=="/"||op=="%")&&b==0.0->"Cannot divide by zero";v==null->"Calculation error";else->a.toString()+" "+op+" "+b+" = "+fmt(v)};result=text;if(v!=null){history=(listOf(text)+history).take(20);p.edit().putString("history",JSONArray(history).toString()).apply()}},modifier=Modifier.weight(1f)){Text(label,fontSize=18.sp)}}};Spacer(Modifier.height(6.dp))}
 Row(verticalAlignment=Alignment.CenterVertically){Text("RECENT HISTORY",color=accent,fontSize=10.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));TextButton(onClick={history=emptyList();p.edit().remove("history").apply()}){Text("Clear")}};if(history.isEmpty())Text("No calculations yet.",color=muted,fontSize=12.sp);history.forEach{Text(it,color=fg,fontSize=12.sp,modifier=Modifier.padding(vertical=4.dp))};Back{app="";tab="Apps"}}
 app=="To-do List"->{Head("MY TASKS","Plan your day, one step at a time",fg,muted,accent);Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(taskText,{taskText=it},modifier=Modifier.weight(1f),label={Text("New task")},singleLine=true);Button(onClick={val s=taskText.trim();if(s.isNotEmpty()){tasks=tasks+Task(System.currentTimeMillis(),s,false);writeTasks(p,tasks);taskText=""}}){Text("+")}};Spacer(Modifier.height(12.dp));val left=tasks.count{!it.done};Surface(color=card,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()){Text(tasks.size.toString()+" tasks • "+left+" remaining • "+(tasks.size-left)+" completed",color=fg,modifier=Modifier.padding(14.dp))};Spacer(Modifier.height(10.dp));if(tasks.isEmpty())Text("No tasks yet. Add your first task above.",color=muted,fontSize=12.sp);tasks.forEach{task->Surface(color=panel,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(bottom=8.dp).animateContentSize()){Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically){Checkbox(task.done,{checked->tasks=tasks.map{if(it.id==task.id)it.copy(done=checked)else it};writeTasks(p,tasks)});Text(task.title,color=if(task.done)muted else fg,modifier=Modifier.weight(1f),fontSize=13.sp);TextButton(onClick={tasks=tasks.filterNot{it.id==task.id};writeTasks(p,tasks)}){Text("Delete",color=Color(0xFFE87979))}}}};Back{app="";tab="Apps"}}
 app=="Projects"->{Head("PROJECTS","Things you're building and learning",fg,muted,accent);Info("Dial for Help","Home-service platform • In progress",panel,fg,muted,accent);Info("Native Android","Kotlin and Jetpack Compose",panel,fg,muted,accent);Info("FastAPI Backend","Python API • Learning",panel,fg,muted,accent);Back{app="";tab="Apps"}}
 app=="About"->{Head("ABOUT","SHIVA REBUILD • Version 2.0",fg,muted,accent);Info("Purpose","A personal Android hub for mini-apps, tools and settings.",panel,fg,muted,accent);Info("Technology","Native Android • Kotlin • Jetpack Compose",panel,fg,muted,accent);Back{app="";tab="Apps"}}
 tab=="Home"->{Surface(color=panel,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth().animateContentSize()){Column(Modifier.padding(21.dp)){Text("WELCOME BACK",color=Mint,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=2.sp);Spacer(Modifier.height(10.dp));Text("Your phone. Your space. Your control.",color=fg,fontSize=25.sp,lineHeight=31.sp,fontWeight=FontWeight.ExtraBold);Spacer(Modifier.height(8.dp));Text("A personal hub for notes, calculations, daily tasks and more.",color=muted,fontSize=13.sp);Spacer(Modifier.height(16.dp));Button(onClick={tab="Apps"}){Text("Explore your apps →")}}};Spacer(Modifier.height(20.dp));Head("QUICK ACCESS","Pick up where you need",fg,muted,accent);Info("✎ Notes","Write and save notes permanently",panel,fg,muted,accent){app="Notes"};Info("＋ Calculator","Calculate with saved history",panel,fg,muted,accent){app="Calculator"};Info("✓ To-do List","Keep track of your tasks",panel,fg,muted,accent){app="To-do List"}}
 tab=="Apps"->{Head("APP LIBRARY","Your everyday mini-apps",fg,muted,accent);Info("✎ Notes","Write and save notes permanently",panel,fg,muted,accent){app="Notes"};Info("＋ Calculator","Arithmetic, remainder and history",panel,fg,muted,accent){app="Calculator"};Info("✓ To-do List","Add, complete and delete tasks",panel,fg,muted,accent){app="To-do List"};Info("▦ Projects","Your development projects",panel,fg,muted,accent){app="Projects"};Info("ⓘ About","App information",panel,fg,muted,accent){app="About"}}
 tab=="Tools"->{Head("TOOLS","Quick access to utilities",fg,muted,accent);Info("Calculator","Calculate and review recent results",panel,fg,muted,accent){app="Calculator"};Info("Quick Notes","Keep notes on this device",panel,fg,muted,accent){app="Notes"};Info("Task Manager","Organize your to-do list",panel,fg,muted,accent){app="To-do List"}}
 else->{Head("SETTINGS","Make the hub feel like yours",fg,muted,accent);Setting("Dark appearance","Switch between dark and light themes",dark,{dark=it;p.edit().putBoolean("dark_mode",it).apply()},panel,fg,muted);Setting("Notifications preference","Save your local preference",notify,{notify=it;p.edit().putBoolean("notifications",it).apply()},panel,fg,muted);Spacer(Modifier.height(10.dp));Text("ACCENT COLOR",color=accent,fontSize=10.sp,fontWeight=FontWeight.Bold);Row(horizontalArrangement=Arrangement.spacedBy(12.dp),modifier=Modifier.padding(top=10.dp)){accents.forEachIndexed{i,c->Surface(color=c,shape=CircleShape,modifier=Modifier.size(42.dp).clickable{accentId=i;p.edit().putInt("accent",i).apply()}){Box(contentAlignment=Alignment.Center){if(accentId==i)Text("✓",color=Ink)}}}};Spacer(Modifier.height(18.dp));Info("Version","SHIVA REBUILD • 2.0",panel,fg,muted,accent);Info("On-device storage","Notes, tasks, calculator history and theme preferences stay on this phone.",panel,fg,muted,accent)}
 }
 Spacer(Modifier.height(20.dp));Text("SHIVA REBUILD • MADE TO GROW",color=muted,fontSize=9.sp,modifier=Modifier.align(Alignment.CenterHorizontally))
 }
 }}
}
private fun fmt(v:Double)=if(v.isFinite()&&v%1.0==0.0)v.toLong().toString()else v.toString()
private fun readTasks(p:android.content.SharedPreferences):List<Task> = try{val a=JSONArray(p.getString("tasks","[]"));(0 until a.length()).map{val o=a.getJSONObject(it);Task(o.getLong("id"),o.getString("title"),o.getBoolean("done"))}}catch(_:Exception){emptyList()}
private fun writeTasks(p:android.content.SharedPreferences,t:List<Task>){val a=JSONArray();t.forEach{a.put(JSONObject().put("id",it.id).put("title",it.title).put("done",it.done))};p.edit().putString("tasks",a.toString()).apply()}
private fun readHistory(p:android.content.SharedPreferences):List<String> = try{val a=JSONArray(p.getString("history","[]"));(0 until a.length()).map{a.getString(it)}}catch(_:Exception){emptyList()}
@Composable private fun Head(t:String,s:String,fg:Color,muted:Color,a:Color){Text(t,color=a,fontSize=10.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=1.6.sp);Spacer(Modifier.height(6.dp));Text(s,color=fg,fontSize=21.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(15.dp))}
@Composable private fun Info(t:String,s:String,p:Color,fg:Color,m:Color,a:Color,click:(()->Unit)?=null){Surface(modifier=Modifier.fillMaxWidth().padding(bottom=10.dp).animateContentSize().then(if(click!=null)Modifier.clickable{click()}else Modifier),color=p,shape=RoundedCornerShape(17.dp)){Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(t,color=fg,fontSize=14.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(5.dp));Text(s,color=m,fontSize=11.sp,lineHeight=16.sp)};if(click!=null)Text("›",color=a,fontSize=24.sp)}}}
@Composable private fun Setting(t:String,s:String,v:Boolean,change:(Boolean)->Unit,p:Color,fg:Color,m:Color){Surface(color=p,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().padding(bottom=10.dp)){Row(Modifier.padding(15.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(t,color=fg,fontWeight=FontWeight.Bold,fontSize=14.sp);Text(s,color=m,fontSize=11.sp)};Switch(v,change)}}}
@Composable private fun Back(click:()->Unit){TextButton(onClick=click){Text("← Back")}}
