// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
import java.util.*;
/** An explicit persisted tree grant; remote/unknown providers are never declared offline. */
final class DocumentTreeOutput {
 private final Context context;private final ContentResolver resolver;private final Uri tree;DocumentTreeOutput(Context context,OutputStorage.Destination destination)throws IOException{this.context=context;resolver=context.getContentResolver();tree=destination.grantUri;if(tree==null||!DocumentsContract.isTreeUri(tree))throw new IOException("Selecione uma pasta para salvar.");boolean granted=false;for(UriPermission permission:resolver.getPersistedUriPermissions())if(tree.equals(permission.getUri())&&permission.isWritePermission()&&permission.isReadPermission())granted=true;if(!granted)throw new IOException("O acesso à pasta expirou. Selecione-a novamente; o arquivo concluído foi preservado.");if(!destination.relativePath.isEmpty())throw new IOException("Selecione diretamente a pasta de destino.");}
 boolean availableOffline(){return MediaFileStore.provenLocalUri(context,tree);}
 Uri create(OutputStorage.Destination destination)throws IOException{Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));Uri created=DocumentsContract.createDocument(resolver,parent,destination.mime,destination.displayName);if(created==null)throw new IOException("A pasta não aceita novos arquivos.");return created;}
 Uri complete(Uri uri,String name){return uri;}
 void removeCreated(Uri uri)throws IOException{if(!Objects.equals(tree.getAuthority(),uri.getAuthority()))throw new IOException("O arquivo não pertence à pasta escolhida.");try{DocumentsContract.deleteDocument(resolver,uri);}catch(FileNotFoundException alreadyRemoved){/* A prior failed attempt already removed only its own document. */}}
}
