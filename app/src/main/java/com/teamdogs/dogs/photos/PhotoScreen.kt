package com.teamdogs.dogs.photos

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.localized
import com.teamdogs.dogs.AppLanguage
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.teamdogs.dogs.group.GroupSnapshot
import com.teamdogs.dogs.group.Photo
import com.teamdogs.dogs.prototype.PhotoViewer
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DogsTheme
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.CancellationException
import java.io.File

@Composable fun rememberPhotoModel(uid: String, groupId: String): PhotoViewModel {
    val context=LocalContext.current.applicationContext
    val store=remember(uid,groupId) { ViewModelStore() }
    DisposableEffect(store) { onDispose { store.clear() } }
    return remember(store) { ViewModelProvider(store,object: ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T: ViewModel> create(modelClass: Class<T>): T =
            PhotoViewModel(FirebasePhotoRepository(context,uid,groupId)) as T
    })[PhotoViewModel::class.java] }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable fun PhotoAlbum(model: PhotoViewModel, group: GroupSnapshot) {
    val ui by model.state.collectAsStateWithLifecycle()
    val owner=LocalLifecycleOwner.current
    DisposableEffect(owner,model) {
        val observer=LifecycleEventObserver { _,e->if(e==Lifecycle.Event.ON_RESUME) model.refresh() }
        owner.lifecycle.addObserver(observer); onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(model) { model.refresh() }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var tag by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<Photo?>(null) }
    var deleting by remember { mutableStateOf<Photo?>(null) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri->selectedUri=uri;tag=null }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.dogs_family_album),style=MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.dogs_keep_your_favorite_moments_together),style=MaterialTheme.typography.bodySmall,color=DogsTheme.colors.textTertiary)
        }
        IconButton(onClick=model::refresh,enabled=!ui.loading) { Icon(DogsIcons.Refresh,stringResource(R.string.dogs_refresh)) }
        Button(onClick={picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))},
            enabled=!ui.busy && ui.draft==null,modifier=Modifier.heightIn(min=44.dp).testTag("photo-add"),shape=CircleShape,
            contentPadding=PaddingValues(horizontal=16.dp)) {
            Icon(DogsIcons.Plus,null,Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.dogs_add_photo),style=MaterialTheme.typography.labelLarge)
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        DogChip(stringResource(R.string.dogs_all),ui.filter==null,{model.select(null)})
        DogChip(stringResource(R.string.dogs_shared),ui.filter=="",{model.select("")},Modifier.testTag("photo-filter-common"))
        group.dogs.forEach { dog->DogChip(dog.name,ui.filter==dog.id,{model.select(dog.id)},dogId=dog.id) }
    }
    if(ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.primary,trackColor=DogsTheme.colors.divider)
    ui.error?.let { Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Icon(DogsIcons.Info,null,Modifier.size(16.dp),tint=MaterialTheme.colorScheme.error)
        Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall) } }
    ui.draft?.let { draft->
        FeatureCard {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                AsyncImage(draft.file,stringResource(R.string.dogs_photo_to_upload),Modifier.size(72.dp).clip(MaterialTheme.shapes.small),contentScale=ContentScale.Crop)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(group.dogs.find { it.id==draft.dogId }?.name ?: stringResource(R.string.dogs_shared),style=MaterialTheme.typography.titleSmall)
                    if(ui.busy) {
                        LinearProgressIndicator(progress={ui.progress},modifier=Modifier.fillMaxWidth(),
                            color=MaterialTheme.colorScheme.primary,trackColor=DogsTheme.colors.divider,drawStopIndicator={})
                        Text(if(ui.progress>=.9f) stringResource(R.string.dogs_finishing_up) else localized("올리는 중 ${(ui.progress*100).toInt()}%", "Uploading ${(ui.progress*100).toInt()}%"),
                            style=MaterialTheme.typography.labelMedium,color=DogsTheme.colors.textTertiary)
                    } else Text(stringResource(R.string.dogs_upload_failed_try_again_or_cancel),style=MaterialTheme.typography.labelMedium,color=DogsTheme.colors.attention)
                }
            }
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                InverseButton(stringResource(R.string.dogs_retry_upload),model::upload,Modifier.testTag("photo-upload"),enabled=!ui.busy)
                SecondaryButton(stringResource(R.string.dogs_cancel_upload),model::discard,enabled=!ui.busy,height=40.dp)
            }
        }
    }
    if(ui.busy && ui.draft==null) LinearProgressIndicator(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.primary,trackColor=DogsTheme.colors.divider)
    if(!ui.loading && ui.photos.isEmpty()) Text(stringResource(R.string.dogs_no_photos_yet_share_your_first_memory),style=MaterialTheme.typography.bodyMedium,color=DogsTheme.colors.textTertiary)
    PhotoRows(ui.photos,model.repository) { detail=it }
    if(ui.hasMore) SecondaryButton(stringResource(R.string.dogs_more_photos),model::more,Modifier.fillMaxWidth(),enabled=!ui.loading,height=44.dp)
    selectedUri?.let { uri->AlertDialog(
        onDismissRequest={selectedUri=null},
        containerColor=MaterialTheme.colorScheme.background,
        tonalElevation=0.dp,
        shape=RoundedCornerShape(28.dp),
        title={Text(stringResource(R.string.dogs_add_photo),fontWeight=FontWeight.SemiBold)},
        text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
                    AsyncImage(uri,stringResource(R.string.dogs_selected_photo),Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                }
                Spacer(Modifier.height(24.dp))
                Text(stringResource(R.string.dogs_tag_a_dog),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,
                    color=MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.dogs_leave_unselected_to_share_with_the_whole),style=MaterialTheme.typography.bodySmall,
                    color=MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    DogChip(stringResource(R.string.dogs_shared),tag==null,{tag=null})
                    group.dogs.forEach { dog->DogChip(dog.name,tag==dog.id,{tag=if(tag==dog.id) null else dog.id},dogId=dog.id) }
                }
            }
        },
        confirmButton={PrimaryButton(stringResource(R.string.dogs_upload),{model.prepare(uri,tag);selectedUri=null})},
        dismissButton={TextButton(onClick={selectedUri=null}){Text(stringResource(R.string.dogs_cancel))}}
    ) }
    detail?.let { photo->
        val canDelete=photo.uploader_id==group.user.id || group.group.leader_id==group.user.id
        PhotoViewer(group.dogs.find { it.id==photo.dog_id }?.name ?: stringResource(R.string.dogs_shared_photo),onClose={detail=null},
            subtitle=photo.created_at?.toDate()?.toInstant()?.atZone(java.time.ZoneId.of(group.group.timezone))
                ?.format(java.time.format.DateTimeFormatter.ofPattern(localized("M월 d일 a h:mm", "MMM d, h:mm a"),AppLanguage.locale)),
            actions={ if(canDelete) TextButton(onClick={deleting=photo;detail=null},enabled=!ui.busy,
                colors=ButtonDefaults.textButtonColors(contentColor=DogsTheme.colors.onViewer)) {
                Icon(DogsIcons.Trash,null,Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.dogs_delete)) } }) {
            CloudPhoto(photo,model.repository,false,Modifier.fillMaxWidth().aspectRatio(1f))
        }
    }
    deleting?.let { photo->AlertDialog(onDismissRequest={deleting=null},title={Text(stringResource(R.string.dogs_delete_photo))},text={Text(stringResource(R.string.dogs_this_removes_the_photo_from_the_album))},confirmButton={TextButton(onClick={model.delete(photo.id);deleting=null},colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text(stringResource(R.string.dogs_delete))}},dismissButton={TextButton(onClick={deleting=null}){Text(stringResource(R.string.dogs_cancel))}}) }
}
@Composable fun RecentPhotos(model: PhotoViewModel, group: GroupSnapshot, dogId: String?, onOpen: ()->Unit) {
    var photos by remember { mutableStateOf<List<Photo>>(emptyList()) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(model,dogId,group) {
        photos=emptyList(); error=false
        try { photos=model.repository.list(dogId,limit=3).photos }
        catch(e: CancellationException){throw e} catch(_:Exception){error=true}
    }
    if(error) Text(stringResource(R.string.dogs_could_not_load_recent_photos_check_the),style=MaterialTheme.typography.bodyMedium,color=DogsTheme.colors.textTertiary)
    else if(photos.isEmpty()) Text(stringResource(R.string.dogs_add_a_memory_to_the_family_album),style=MaterialTheme.typography.bodyMedium,color=DogsTheme.colors.textTertiary)
    PhotoRows(photos,model.repository) {onOpen()}
}
@Composable private fun PhotoRows(photos: List<Photo>, repository: PhotoRepository, onClick: (Photo)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) { photos.chunked(3).forEach { row->Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        row.forEach { photo->Column(Modifier.weight(1f).testTag("photo-item-${photo.id}").clickable(onClickLabel=stringResource(R.string.dogs_view_photo)) {onClick(photo)}) {
            CloudPhoto(photo,repository,true,Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.small))
        } }
        repeat(3-row.size){Spacer(Modifier.weight(1f))}
    } } }
}
@Composable private fun CloudPhoto(photo: Photo, repository: PhotoRepository, thumbnail: Boolean, modifier: Modifier) {
    var file by remember(photo.id,repository,thumbnail) { mutableStateOf<File?>(null) }
    var failed by remember(photo.id,repository,thumbnail) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(photo.id,repository,thumbnail,retry) {
        failed=false;file=null
        try { file=repository.image(photo,thumbnail) }
        catch(e:CancellationException){throw e} catch(_:Exception){failed=true}
    }
    if(file!=null) AsyncImage(file,stringResource(R.string.dogs_dog_photo),modifier,contentScale=if(thumbnail) ContentScale.Crop else ContentScale.Fit)
    else Box(modifier.background(DogsTheme.colors.photoPlaceholder),contentAlignment=Alignment.Center) {
        // In the grid the whole tile opens the viewer, so a failed thumbnail shows a passive icon; retry lives in the viewer.
        if(failed && thumbnail) Icon(DogsIcons.Paw,stringResource(R.string.dogs_could_not_load_photo),Modifier.size(24.dp),tint=DogsTheme.colors.textTertiary)
        else if(failed) TextButton(onClick={retry++}) {Text(stringResource(R.string.dogs_reload))}
        else CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp,color=DogsTheme.colors.textTertiary)
    }
}
