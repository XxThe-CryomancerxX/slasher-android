# Ativar o login Google no Slasher 0.10.0

O login identifica um perfil local: playlists, referências online e cápsulas
mensais ficam separadas por conta neste aparelho. O código usa o seletor nativo
Credential Manager e valida assinatura, issuer, audience, validade e nonce do
ID token. Guarda somente o perfil verificado; o token é descartado. O fluxo
segue o [Sign in with Google para Android](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation)
e as [regras de validação OpenID Connect do Google](https://developers.google.com/identity/openid-connect/openid-connect).

O **ID público do cliente OAuth Web** informado pelo responsável já está
incorporado ao valor padrão de build:

`973275259517-m1tgjoveb44ab9huhsvi1ju3u3vcb5k1.apps.googleusercontent.com`

O código fica configurado para solicitar o login nativo com esse audience.
O cadastro do cliente Android e do certificado no mesmo projeto ainda precisa
ser confirmado no Google Cloud; o seletor com uma conta Google real também
aguarda teste. O modo visitante continua disponível. Firebase, backup e
sincronização de playlists entre aparelhos requerem uma implementação separada.

## 1. Criar ou escolher o projeto

Abra o [Google Cloud Console](https://console.cloud.google.com/) com sua conta,
selecione um projeto e entre em **Google Auth Platform**. Os painéis usados aqui
são **Branding**, **Audience** e **Clients**. Na primeira configuração, clique
em **Get started** e preencha nome, e-mail de suporte e contato do responsável.
Use **Slasher** como nome do aplicativo. [Guia oficial da Google Auth Platform](https://support.google.com/cloud/answer/15544987?hl=en).

Em **Audience**, escolha **External** para usar uma conta Google pessoal.
Durante o teste, mantenha **Testing** e adicione o e-mail da conta que usará no
aparelho em **Test users → Add users → Save**. Contas de uma organização podem
ter regras próprias. [Configurar consentimento e test users](https://developers.google.com/workspace/guides/configure-oauth-consent),
[gerenciar Audience](https://support.google.com/cloud/answer/15549945?hl=en).

## 2. Criar o cliente Android

No mesmo projeto, abra **Clients → Create client** e escolha **Android**.
Preencha estes dados do APK local:

| Campo | Valor |
|---|---|
| Nome | `Slasher Android local` |
| Package name | `com.slasher.app` |
| SHA-1 certificate fingerprint | `4E:A7:35:BF:4B:2A:B7:EA:C6:E1:C3:DF:9D:CD:3A:12:48:34:4C:65` |

Esse SHA-1 foi conferido no APK 0.9.0 pelo `apksigner`; a 0.10.0 usa a mesma
chave local de teste. Ao assinar com outra chave ou usar Play App Signing,
cadastre o certificado do APK efetivamente instalado. O certificado de upload
pode diferir do certificado distribuído pelo Google Play.
[Autenticação do cliente e certificados](https://developers.google.com/android/guides/client-auth).

## 3. Criar o cliente Web

Ainda no mesmo projeto, escolha **Clients → Create client → Web application**.
Use um nome como `Slasher identidade`. Para este fluxo nativo, deixe os campos
de origens JavaScript e redirect URIs vazios. Copie o **Client ID** completo,
terminado em `.apps.googleusercontent.com`. O Google orienta criar os clientes
Android e Web para esse fluxo. [Codelab oficial: configurar os dois clientes](https://codelabs.developers.google.com/sign-in-with-google-android).

O valor usado no Slasher é o **Client ID Web**; ele define o audience esperado
no ID token. O ID Android fica associado ao package e ao certificado no console.
Essa escolha segue a [configuração do pedido nativo](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation).
O Client ID é público. Senha da conta, Client Secret, chave de serviço e tokens
de usuário ficam fora dessa configuração.

## 4. Compilar com o ID público

O fonte já contém o ID público acima como padrão, portanto o build normal o usa:

```sh
rtk proxy ./gradlew :app:assembleRelease
```

Para escolher explicitamente o mesmo audience ou substituir por outro cliente
Web real, use o parâmetro de build:

```sh
rtk proxy ./gradlew :app:assembleRelease -PslasherGoogleWebClientId='973275259517-m1tgjoveb44ab9huhsvi1ju3u3vcb5k1.apps.googleusercontent.com'
```

Também é possível passar a variável de ambiente reconhecida pelo projeto:

```sh
rtk proxy env SLASHER_GOOGLE_WEB_CLIENT_ID='973275259517-m1tgjoveb44ab9huhsvi1ju3u3vcb5k1.apps.googleusercontent.com' ./gradlew :app:assembleRelease
```

O parâmetro Gradle tem preferência sobre a variável; sem os dois, vale o ID
incorporado ao fonte. Um override explicitamente vazio gera `configured=false`
e conserva o modo visitante. A configuração é validada durante o build; trocar
o ID exige recompilar o APK. O arquivo gerado fica em
`app/build/outputs/apk/release/app-release.apk`. Para gerar os pacotes versionados
de APK e fontes após as verificações:

```sh
rtk proxy python3 scripts/package-release.py
```

Para reproduzir esta compilação a partir das fontes, mantenha o audience padrão
ou forneça explicitamente o mesmo ID público ao Gradle. O projeto mantém seus parâmetros de build no
`app/build.gradle`; não é necessário colocar segredo no código ou no ZIP.

## 5. Testar no aparelho

Instale o APK configurado em um aparelho com Serviços do Google Play e uma conta
Google disponível. Toque em **Entrar** no cabeçalho e depois em **Entrar com
Google**; escolha a conta adicionada
aos test users e conclua o seletor nativo. O teste oficial também exige uma conta
no dispositivo. [Preparar aparelho e testar o login](https://codelabs.developers.google.com/sign-in-with-google-android).

Confirme que o nome exibido vem da conta, crie uma playlist, saia e volte ao
visitante. Os dados do visitante devem continuar disponíveis. Entrar com uma
segunda conta abre suas próprias coleções e cápsulas; retornar à primeira conta
reabre os dados locais dela. O Slasher não copia implicitamente as coleções do
visitante para uma conta Google.

## Estado de validação

`qa/auth-regression-0.10.0.json` registra 72 asserções aprovadas com RSA e JWKS
gerados para o teste: assinatura/tamper, alg inválido, chave errada, audience,
issuer, expiração, nonce, perfis mínimos, isolamento real dos repositórios,
callbacks atrasados e falha de persistência. O caso de falha anterior à correção
foi preservado em `qa/auth-regression-0.10.0-before-store-fix.json`.

Esses testes de host não acionaram uma conta Google real nem o seletor nativo.
O Client ID Web já foi fornecido e incorporado. O registro do cliente Android
com package/SHA-1 não foi confirmado de forma independente, e o primeiro teste
interativo exige um dispositivo com Google Play. O login desta versão organiza dados locais
e não concede acesso a uma API remota protegida nem sincronização em nuvem.
