# AnoteVocê (Android)

Aplicativo nativo Android em **Kotlin** e **Jetpack Compose** para criação e organização de notas pessoais, reescrito a partir do projeto original em React/Capacitor.

## Recursos

- **Pastas e Organização**: Pasta raiz *Todas no Meu Phone*, pasta padrão *Notas*, criação, renomeação, reordenação por arraste e exclusão (movendo notas abertas para *Apagadas* e preservando notas bloqueadas).
- **Lixeira com Retenção de 30 Dias**: Notas apagadas podem ser restauradas ou excluídas definitivamente, com limpeza automática após 30 dias.
- **Lista e Galeria + Busca**: Alternância entre lista e grade em 2 colunas, fixação de notas por gesto de deslizar à direita e busca instantânea (ocultando conteúdo de notas bloqueadas).
- **Editor Completo**:
  - Formatação de hierarquia (*Título*, *Cabeçalho*, *Subtítulo*, *Corpo*) e estilos (*Negrito*, *Itálico*, *Sublinhado*, *Tachado*) persistidos por nota.
  - Tamanho de fonte ajustável na sessão (`17` a `25`), listas com marcadores/travessão/numeradas com continuação automática e recuo.
  - Cores de texto, marca-texto por trecho ou texto completo, cor da página e fundo pautado (*Linhas*).
  - Desfazer e refazer globais no corpo da nota.
  - Checklist interativo com opção de ordenação automática dos itens concluídos.
  - Tabela editável (adicionar linhas/colunas e excluir tabela).
  - Scanner de documentos com **CameraX** e visualizador em tela cheia.
- **Segurança por Senha**: Bloqueio de notas com hash SHA-256 com salt (20.000 iterações), dica opcional, bloqueio imediato ao sair do app e bloqueio automático após 60s de inatividade.
- **Perfil, Backup e Compartilhamento**:
  - Perfil com foto (seletor do sistema ou câmera frontal), ajuste de posição/zoom/rotação, nome, telefone e e-mail.
  - Exportação e compartilhamento de backup JSON compatível (`AnoteVocê`), além de restauração/mesclagem via seletor de documentos.
  - Recebimento de textos compartilhados por outros aplicativos (`ACTION_SEND`) com escolha da pasta de destino.
