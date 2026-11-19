package com.astra.agent

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import com.astra.agent.data.*
import java.util.Locale

private val Electric=Color(0xFF007BFF); private val Deep=Color(0xFF0A254A); private val Ice=Color(0xFFDCEBFF)
class MainActivity:ComponentActivity(){
 private var tts:TextToSpeech?=null
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
 tts=TextToSpeech(this){status->if(status==TextToSpeech.SUCCESS)tts?.language=Locale.getDefault()}
 val repo=AstraRepository(AstraDatabase.get(this).dao())
 setContent { AstraShell(repo, {text->tts?.speak(text,TextToSpeech.QUEUE_FLUSH,null,"astra")}) } }
 override fun onDestroy(){tts?.shutdown();super.onDestroy()}
}
@Composable fun AstraShell(repo:AstraRepository,speak:(String)->Unit){
 var tab by remember{mutableStateOf(0)}; var dark by remember{mutableStateOf(false)}
 val messages by repo.messages.collectAsStateWithLifecycle(initialValue=emptyList())
 val tasks by repo.tasks.collectAsStateWithLifecycle(initialValue=emptyList())
 val memories by repo.memories.collectAsStateWithLifecycle(initialValue=emptyList())
 MaterialTheme(colorScheme=if(dark)darkColorScheme(primary=Electric)else lightColorScheme(primary=Electric)){
 Scaffold(bottomBar={NavigationBar{listOf("Home","Chat","Tasks","Memory","Tools","Settings").forEachIndexed{i,label->NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Icon(listOf(Icons.Default.Home,Icons.Default.Chat,Icons.Default.Checklist,Icons.Default.Bookmark,Icons.Default.Build,Icons.Default.Settings)[i],label)} ,label={Text(label)})}}){p->
 Box(Modifier.fillMaxSize().padding(p).background(if(dark)Color(0xFF071426)else Color(0xFFF5F8FF))){
 when(tab){
 0->HomeScreen({tab=1},{tab=2},{tab=3})
 1->ChatScreen(messages,repo,speak)
 2->TaskScreen(tasks,repo)
 3->MemoryScreen(memories,repo)
 4->ToolsScreen()
 else->SettingsScreen(dark,{dark=it})
 }
 } } }
}
@Composable fun HomeScreen(chat:()->Unit,tasks:()->Unit,mem:()->Unit){
 Column(Modifier.fillMaxSize().padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column{Text("AD ASTRA",color=Electric,fontWeight=FontWeight.Bold,letterSpacing=3.sp);Text("Personal assistant",color=Deep)};Spacer(Modifier.weight(1f));Text("LOCAL",color=Electric,fontSize=12.sp)}
 Spacer(Modifier.height(36.dp))
 Box(Modifier.size(185.dp).background(Brush.radialGradient(listOf(Color(0xFFB8D8FF),Electric,Deep)),CircleShape),contentAlignment=Alignment.Center){Box(Modifier.size(115.dp).background(Brush.radialGradient(listOf(Color.White,Ice,Electric)),CircleShape))}
 Spacer(Modifier.height(24.dp));Text("Hello. I'm Astra.",fontSize=26.sp,fontWeight=FontWeight.Bold,color=Deep);Text("Your assistant is ready for a conversation.",color=Color.Gray)
 Spacer(Modifier.height(18.dp));Button(chat,Modifier.fillMaxWidth().height(55.dp),shape=RoundedCornerShape(18.dp)){Icon(Icons.Default.Chat,null);Spacer(Modifier.width(8.dp));Text("Open conversation")}
 Spacer(Modifier.height(25.dp));Text("QUICK ACCESS",Modifier.align(Alignment.Start),color=Electric,fontWeight=FontWeight.Bold)
 Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){Quick("Tasks","Task tracker",tasks,Modifier.weight(1f));Quick("Memory","Saved notes",mem,Modifier.weight(1f))}
 Spacer(Modifier.height(22.dp));Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=Color.White)){Column(Modifier.padding(16.dp)){Text("BUILD STATUS",color=Electric,fontWeight=FontWeight.Bold);Text("Local UI and database foundations. AI and automation connectors are not active yet.",color=Deep)}}}
}
@Composable fun Quick(a:String,b:String,go:()->Unit,m:Modifier){Card(m.height(100.dp),onClick=go,shape=RoundedCornerShape(18.dp),colors=CardDefaults.cardColors(containerColor=Ice)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.Center){Text(a,fontWeight=FontWeight.Bold,color=Deep);Text(b,fontSize=12.sp,color=Deep)}}}
@Composable fun ChatScreen(messages:List<MessageEntity>,repo:AstraRepository,speak:(String)->Unit){
 var input by remember{mutableStateOf("")}; val scope= rememberCoroutineScope()
 val speech=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){r->if(r.resultCode==-1){val words=r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull();if(words!=null)input=words}}
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted){try{speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE,""))}catch(_:Exception){}}}
 Column(Modifier.fillMaxSize().padding(12.dp)){
 Text("Conversation",fontSize=23.sp,fontWeight=FontWeight.Bold,color=Deep);Text("Prototype: messages are stored locally.",fontSize=12.sp,color=Color.Gray)
 LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){items(messages){m->Row(Modifier.fillMaxWidth(),horizontalArrangement=if(m.isUser)Arrangement.End else Arrangement.Start){Surface(color=if(m.isUser)Electric else Color.White,shape=RoundedCornerShape(16.dp)){Text(m.text,Modifier.padding(12.dp),color=if(m.isUser)Color.White else Deep)}}}}
 Row(verticalAlignment=Alignment.CenterVertically){IconButton(onClick={permission.launch(Manifest.permission.RECORD_AUDIO)}){Icon(Icons.Default.Mic,"Voice input",tint=Electric)};TextField(input,{input=it},Modifier.weight(1f),placeholder={Text("Message Astra…")},maxLines=4);IconButton(onClick={if(input.isNotBlank()){val s=input.trim();input="";scope.launch{repo.send(s)}}){Icon(Icons.Default.Send,"Send",tint=Electric)}}
 }
 }
}
@Composable fun TaskScreen(tasks:List<TaskEntity>,repo:AstraRepository){
 var title by remember{mutableStateOf("")};val scope=rememberCoroutineScope()
 Column(Modifier.fillMaxSize().padding(16.dp)){Text("Task Center",fontSize=24.sp,fontWeight=FontWeight.Bold,color=Deep);Row{TextField(title,{title=it},Modifier.weight(1f),placeholder={Text("Add a task")});IconButton(onClick={if(title.isNotBlank()){val s=title.trim();title="";scope.launch{repo.addTask(s)}}}){Icon(Icons.Default.Add,"Add")}}
 LazyColumn{items(tasks){t->ListItem(headlineContent={Text(t.title)},supportingContent={Text(t.status)},trailingContent={IconButton(onClick={scope.launch{repo.deleteTask(t.id)}}){Icon(Icons.Default.Delete,"Delete")})}}}}
}
@Composable fun MemoryScreen(memories:List<MemoryEntity>,repo:AstraRepository){
 var text by remember{mutableStateOf("")};val scope=rememberCoroutineScope()
 Column(Modifier.fillMaxSize().padding(16.dp)){Text("Memory Center",fontSize=24.sp,fontWeight=FontWeight.Bold,color=Deep);Text("Notes saved here remain on this device.",color=Color.Gray);Row{TextField(text,{text=it},Modifier.weight(1f),placeholder={Text("Write a memory")});IconButton(onClick={if(text.isNotBlank()){val s=text.trim();text="";scope.launch{repo.saveMemory(s)}}}){Icon(Icons.Default.Add,"Save")}}
 LazyColumn{items(memories){m->ListItem(headlineContent={Text(m.content)},trailingContent={IconButton(onClick={scope.launch{repo.deleteMemory(m.id)}}){Icon(Icons.Default.Delete,"Delete")}})}}}}
}
@Composable fun ToolsScreen(){Column(Modifier.fillMaxSize().padding(20.dp)){Text("Tool Hub",fontSize=24.sp,fontWeight=FontWeight.Bold,color=Deep);Text("Tool integrations are being built and will require explicit permissions.",color=Color.Gray);listOf("Web research","File workspace","Android actions","Project builder","YouTube research").forEach{ListItem(headlineContent={Text(it)},supportingContent={Text("Not connected yet")},leadingContent={Icon(Icons.Default.Extension,null,tint=Electric)})}}}
@Composable fun SettingsScreen(dark:Boolean,setDark:(Boolean)->Unit){Column(Modifier.fillMaxSize().padding(20.dp)){Text("Settings",fontSize=24.sp,fontWeight=FontWeight.Bold,color=Deep);ListItem(headlineContent={Text("Dark appearance")},trailingContent={Switch(dark,setDark)});Text("AI providers, API credential storage, wake phrase, accessibility permissions, backup and privacy controls will be implemented in later verified stages.",color=Color.Gray)}}
