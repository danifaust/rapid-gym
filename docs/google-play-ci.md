# Publicação do Rapid Gym pelo GitHub

O workflow **Android** roda testes e gera o AAB de release. Em **Actions → Android → Run workflow**, use a branch `main`. A opção **Publish to Google Play internal testing** envia o pacote assinado à faixa **Teste interno**. As notas em português são opcionais. Com ambas as opções desmarcadas, você pode baixar o AAB sem assinatura em **Artifacts**.

A opção **Only verify the upload key and Google Play access** testa a chave de upload com um arquivo descartável e consulta a faixa interna pela API. Essa opção tem prioridade quando marcada e a execução termina sem enviar um AAB.

## Vincule o app novo no Play Console

Crie **Rapid Gym** no Play Console e envie pelo menos uma versão assinada com o pacote `com.danifoust.rapidgym` ao **Teste interno**. Use o identificador desse app para configurar a conta de serviço abaixo. Para os próximos envios, aumente o `versionCode` em `app/build.gradle.kts` acima do maior código já usado no novo app.

## Configure o acesso ao Google Play uma vez

Use um projeto no Google Cloud em que você possa configurar a API do Google Play e o Workload Identity Federation. Crie uma conta de serviço para o workflow. Em **Usuários e permissões** no Play Console, adicione o e-mail dela e conceda apenas no **Rapid Gym** as permissões para ver o app e publicar em faixas de teste. A chave de assinatura do aplicativo permanece sob o Play App Signing. O workflow recebe somente um token temporário da conta de serviço.

Os comandos abaixo criam um pool e um provedor exclusivos para `danifaust/rapid-gym`. Execute no Cloud Shell com `gcloud` autenticado e substitua `SEU_PROJETO_GCP` pelo ID do seu projeto.

```bash
project_id=SEU_PROJETO_GCP
repo_id=1480058365
owner_id=52764616
pool=rapid-gym-ci
provider=github
account="rapid-gym-play@${project_id}.iam.gserviceaccount.com"

project_number="$(gcloud projects describe "$project_id" --format='value(projectNumber)')"
gcloud services enable androidpublisher.googleapis.com iam.googleapis.com \
  iamcredentials.googleapis.com sts.googleapis.com --project="$project_id"
gcloud iam service-accounts create rapid-gym-play --project="$project_id"
gcloud iam workload-identity-pools create "$pool" --project="$project_id" --location=global
gcloud iam workload-identity-pools providers create-oidc "$provider" \
  --project="$project_id" --location=global --workload-identity-pool="$pool" \
  --issuer-uri=https://token.actions.githubusercontent.com \
  --attribute-mapping='google.subject=assertion.sub,attribute.repository_id=assertion.repository_id' \
  --attribute-condition="assertion.repository_owner_id=='$owner_id' && assertion.repository_id=='$repo_id' && assertion.workflow_ref=='danifaust/rapid-gym/.github/workflows/android.yml@refs/heads/main' && assertion.event_name=='workflow_dispatch'"
pool_path="projects/$project_number/locations/global/workloadIdentityPools/$pool"
gcloud iam service-accounts add-iam-policy-binding "$account" --project="$project_id" \
  --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/$pool_path/attribute.repository_id/$repo_id"
printf '%s\n' "$account" "$pool_path/providers/$provider"
```

Salve os valores exibidos em **Settings → Secrets and variables → Actions → Variables**.

| Variável | Valor |
| --- | --- |
| `PLAY_SERVICE_ACCOUNT` | E-mail da conta de serviço que foi adicionada ao Play Console |
| `PLAY_WORKLOAD_IDENTITY_PROVIDER` | Caminho completo do provedor, com o número do projeto |
| `PLAY_UPLOAD_KEY_ALIAS` | Alias da chave de upload. Opcional para o cofre anterior, que usa `cadimia-upload` |

## Cadastre a chave de upload

Em **Settings → Secrets and variables → Actions → Secrets**, cadastre `PLAY_UPLOAD_KEYSTORE_B64` com o PKCS#12 da **chave de upload do Rapid Gym** em Base64 e `PLAY_UPLOAD_KEYSTORE_PASSWORD` com a senha desse PKCS#12. Se a primeira versão foi assinada com `Cadimia-Upload.kdbx`, exporte localmente o anexo `cadimia-upload.p12` da entrada **Cadimia - chave de upload** e use a senha registrada nessa entrada. A senha-mestra do cofre é usada apenas pelo KeePassXC.

Com o GitHub CLI autenticado no Windows, é possível definir o primeiro secret sem exibir seu conteúdo. Execute na pasta temporária onde você exportou o anexo.

```powershell
[Convert]::ToBase64String([System.IO.File]::ReadAllBytes((Resolve-Path -LiteralPath 'cadimia-upload.p12').Path)) |
  gh secret set PLAY_UPLOAD_KEYSTORE_B64 --repo danifaust/rapid-gym
gh secret set PLAY_UPLOAD_KEYSTORE_PASSWORD --repo danifaust/rapid-gym
```

Ao terminar, remova a cópia temporária do PKCS#12 e preserve seu cofre para backup. Antes do primeiro envio automático, confirme que a primeira versão manual está disponível no teste interno. Se uma execução parar no commit do Google Play, confira a faixa no Console antes de tentar outra vez.

Referências oficiais do [GitHub Actions](https://docs.github.com/actions/security-for-github-actions/security-guides/using-secrets-in-github-actions), do [Google Cloud](https://cloud.google.com/iam/docs/workload-identity-federation-with-deployment-pipelines) e da [API do Google Play](https://developers.google.com/android-publisher/getting_started).
