# AppMetricas — Medidor para Android

Aplicativo Android nativo em **Kotlin e Jetpack Compose**, para medições estimadas por câmera, cálculo de reservatórios, modelagem arquitetônica assistida e captura guiada e reconstrução parcial de superfícies 3D.

**Estado:** em desenvolvimento, ainda não publicado na Play Store. Android 11 ou superior (API 30+).

## Funcionalidades

### Medições e câmera
- Câmera livre na parte superior. Todos os controles ficam em um painel inferior opaco, com botões uniformes, ícones, nomes curtos e descrições acessíveis completas. A prévia CameraX usa TextureView e recorte explícito para preservar a leitura do texto no rodapé.
- Captura de fotografia com CameraX ou importação da galeria.
- Distância por marcação manual de pontos, com escala calibrada por referência física no **mesmo plano**. Permite calibração por moeda brasileira ou distância conhecida (mm, cm, m).
- **Folha A4 ou cartão como referência:** em **Escala**, toque nos quatro cantos. A foto inclinada é corrigida no plano da folha, a orientação é reconhecida e as medidas dos dois lados aparecem para conferência. Se saírem trocadas, **Escala** permite inverter os lados. A margem (±) considera a precisão da marcação.
- **Contorno experimental por toque na fotografia:** seleciona uma região com cor semelhante à do ponto tocado, destaca o contorno e estima largura e altura pela caixa delimitadora. Há três níveis de tolerância para ajustar a seleção.
- **Régua e Área:** o botão **Marcar pontos na foto** congela a imagem, solicita uma referência real e permite marcar extremos ou cantos. As medidas aparecem nas linhas e as pontas podem ser arrastadas. Quando o suporte ARCore já está instalado, a régua e a área abrem em **Auto**, calculando sem tocar e sem informar um tamanho conhecido. O toque simples fica inativo até ativar **Objeto** (selecionar) ou **Pontos** (marcar extremos). A compatibilidade é verificada; **Auto** permite ativar o suporte quando necessário. **Foto** é a alternativa com referência física explícita. Os contornos ao vivo ficam como opção nos ajustes.
- **Auto em objetos (ao vivo):** ao apontar a câmera para um objeto com bordas visíveis (caixa, teclado, livro), **Régua** e **Área** marcam as pontas e ligam com retas, que ficam presas no objeto enquanto a câmera se move, sem tirar foto e sem congelar a imagem. Pequenas ondulações do contorno e cantos arredondados não viram pontas. Em branco, a medida ainda não é conhecida; quando as leituras concordam, as linhas ficam verdes, aparecem o comprimento de cada lado e a área, e a medida se fixa sozinha (seis leituras seguidas e incerteza da distância de até 2%). **Fixar** prende a medida na tela, em Auto, Objeto e na distância de Pontos: ela continua ali ao mover a câmera, com o objeto fora da imagem e até quando o rastreamento falha (os valores ficam no painel), e só sai com **Soltar** ou com o **X**. **Salvar** guarda a medida no histórico. O **X** no canto da câmera tira a medida e volta a medir; em Auto isso também acontece quando o objeto medido fica 1,5 segundo fora da tela, se a medida não estiver fixada. **Objeto** faz o mesmo com o que for tocado. Os cantos são ajustados na imagem completa da câmera. A distância é confirmada pelo deslocamento do próprio contorno enquanto a câmera se move: até lá não há valor, e basta mover o celular uns 5 cm para os lados. Uma leitura de profundidade ou superfície do ARCore que não combina com esse deslocamento é descartada, porque uma distância errada multiplicaria todas as medidas. Objetos elevados (tampo de uma caixa) são medidos pela própria superfície. Arrastar uma ponta também fixa o contorno, para corrigi-lo. A distância do celular até o objeto, ou até o ponto sob a mira, aparece abaixo do título. Os valores em AR trazem uma margem aproximada (±), que cresce com o tamanho, a distância e a variação entre leituras; ela não substitui calibração. **Pontos** usa uma mira central: a distância aparece ao vivo, **Marcar** fixa o ponto que estava sob a mira no instante em que o dedo encostou no botão, combinando vários quadros para descontar o tremor, e **Voltar** retira o último ponto. Uma **lupa** na mira amplia a imagem da câmera ao vivo para acertar o lugar exato; o botão redondo no canto muda o zoom (3×, 6× ou sem zoom) e a escolha fica guardada. Ao arrastar uma ponta, em qualquer modo, a lupa aparece ao lado do dedo, que não esconde o lugar. A mira só fica verde quando a superfície do ARCore não contradiz os pontos confiáveis ao redor dela, para não marcar o chão visto através de uma mesa lisa; os cantos de uma área ficam todos na superfície do primeiro. Marcar, Voltar e Salvar continuam na tela com os botões escondidos.
- **Bordas por IA (no aparelho):** em Auto e Objeto, um modelo de segmentação gratuito (MagicTouch, do MediaPipe, 6 MB, dentro do app) separa o objeto do fundo mesmo com cores parecidas ou textos impressos. A IA só diz onde ficam as bordas; a distância continua vindo do movimento da câmera. Um objeto novo só é aceito quando dois pontos diferentes dele dão a mesma forma, e o ponto tocado ou mirado fica preso no objeto enquanto a câmera se move. Nada é enviado pela internet. Enquanto o modelo carrega, quando ele não encontra um objeto inteiro ou em aparelhos lentos, vale a busca por contraste; **Mais > Ajuda** mostra qual está em uso e o tempo por imagem. Tanques continuam pelo contorno.
- **Cartão ou folha A4 ao lado (ao vivo):** em **Mais > Cartão ou folha ao lado**, o app reconhece o cartão ou a folha perto do objeto, contorna em azul e usa o tamanho conhecido para achar a distância, mesmo com o celular parado e sem sensor de profundidade. A referência precisa estar inteira na imagem, contrastar com o fundo e ficar na mesma altura da face medida, a até 80 cm do objeto. Se o objeto for mais alto que ela, o movimento da câmera corrige. O app verifica sozinho se o aparelho tem sensor de profundidade; sem ele, sugere o cartão quando a distância demora a firmar. Não vale para tanques.
- **Seleção de objetos e arestas:** o toque simples não muda a medição. **Auto** encontra contornos ao reconhecer a superfície; **Objeto** ativa a seleção explícita por toque, e **Pontos** ativa a marcação manual. Na foto, essas ações também exigem ativar um botão; a referência é marcada somente depois de escolher **Escala**. Após calibrar uma referência real, o modo **Objeto** acha as bordas do objeto tocado com a mesma IA da câmera ao vivo, reúne também os contornos por contraste e os segmentos abertos, destaca a seleção com uma varredura luminosa e escurece o entorno. Tocar em outro objeto recalcula somente suas arestas: a régua usa a maior aresta e a área usa o traçado do contorno. **Ampliar seleção** e **Reduzir** percorrem contornos sobrepostos; se não houver um objeto inteiro no lugar tocado, o app avisa em vez de marcar um ponto; **Pontos** permite definir os extremos manualmente. No modo **Objeto** em AR, o toque restringe a busca ao alvo escolhido, mantendo as verificações reais de superfície e estabilidade.
- **Detalhes distantes:** zoom da câmera conforme o suporte do aparelho, fotografia com zoom de 1× a 8× e deslocamento por gesto. O scanner reanalisa o recorte ampliado da imagem original. Pontos **Fino**, **Médio** e **Grande** têm preferência persistente; arrastar uma ponta abre uma lupa. Foto, contornos e toques usam a mesma transformação. O tamanho visual do ponto e o zoom não alteram a escala física. Consulte [MEDICAO_DISTANTE.md](docs/MEDICAO_DISTANTE.md).
- **Contorno ao vivo na câmera (experimental):** busca automática com confirmação em quadros consecutivos. Você também pode tocar no objeto ou **delimitar a área** por dois cantos. A seleção por área restringe a busca para reduzir interferência de fundos semelhantes; permite redefinir a região e ajustar a tolerância de cor. O app informa **estabilidade visual heurística** e avisa se o contorno toca as bordas, está fragmentado ou oscila entre quadros. CameraX processa offline até cerca de quatro quadros por segundo e compartilha recorte/rotação com a prévia. Mostra largura e altura apenas como porcentagens do quadro, nunca centímetros sem calibração.
- Histórico local dos resultados, exclusão individual com confirmação e exportação de relatório PDF A4.
- Calculadora offline de caixas: volume, área de piso e área superficial.

**Limitações:** o contorno ao vivo depende do contraste de cores; não é reconhecimento semântico, rastreamento confiável de objetos nem medição de profundidade. Movimentos rápidos, reflexos, perspectiva e fundos semelhantes podem causar perda da seleção. Mesmo com estabilidade visual aparentemente boa, o contorno pode selecionar o objeto errado, não identificar partes desconectadas ou cortar as bordas de uma área delimitada. Apesar do corte compartilhado, alinhamento e rotação precisam ser validados em celulares físicos. As proporções do quadro **não são centímetros**. Para medir em unidades físicas, capture uma foto e marque uma referência conhecida no mesmo plano e distância do objeto.

A seleção por arestas também é aproximada: não reconhece semanticamente uma cerca inteira, não completa partes ocultas e pode selecionar apenas uma célula da malha. Use a ampliação da seleção ou marque os extremos. As arestas dos demais objetos ficam ocultas por padrão; somente a seleção recebe destaque. Sem escala, a foto informa como calibrar e oferece acesso a Auto, sem exibir centímetros fictícios. O brilho é um efeito visual local; não usa serviços ou modelos da Apple. Uma referência no mesmo plano é necessária na fotografia, preferencialmente de frente. A distância da câmera até a cerca exige profundidade real; o comprimento medido na foto não fornece essa distância.

### Tanques e produtos armazenados
- Tanques cilíndricos verticais, horizontais e esféricos, modelados como sólidos geométricos ideais.
- Calcula capacidade total, volume ocupado e volume livre em metros cúbicos e litros.
- **Tanques pela câmera (ao vivo):** selecione o formato e enquadre o tanque inteiro, visto de lado. O app mede uma dimensão por vez, ao vivo, sem foto e sem congelar a imagem; **Confirmar** usa o valor do momento e passa para a próxima. Como as bordas visíveis de um tanque redondo ficam mais próximas que o diâmetro real, o diâmetro é calculado pela curvatura e pela distância até a frente do tanque. Na altura, a borda de trás vista de cima é descontada. Arrastar uma ponta fixa a medida para corrigir; **Desfaz.** volta ao vivo. **Pontos** permite marcar dois extremos manualmente. A ferramenta requer profundidade ARCore; em outros aparelhos, digite as dimensões. Dimensões externas produzem uma estimativa geométrica.
- Nível do líquido ou produto medido a partir do fundo, com entrada em **metros, centímetros ou percentual da altura interna**.
- Massa estimada opcional, mediante densidade aparente informada em kg/m³.

**Limitação:** o percentual da altura não é igual ao percentual do volume em tanques horizontais ou esféricos. Os cálculos não representam arqueação certificada nem incorporam deformações, fundos irregulares, tubulações, volume morto ou variação de densidade.

### Modo Arquiteto
- Mesma organização da câmera: a planta fica em cima, sem nada sobre ela, e os botões ficam embaixo e podem ser escondidos. Cada etapa (paredes, ajustes, portas, áreas, 3D) tem o próprio botão e, quando falta uma etapa anterior, o app abre a etapa que falta e explica o motivo.
- **Da planta ao 3D com um toque:** escaneie a planta impressa ou abra uma foto da galeria e toque em **Analisar planta**. O app encontra sozinho as paredes, portas e janelas, lê as medidas escritas e abre a maquete 3D, sem marcar escala nem desenhar nada antes. Na folha escaneada, ele também recorta e corrige a perspectiva, com ajuste manual dos cantos. O editor fica para as correções, e **Desfazer** tira tudo o que a análise pôs.
- **Principais opções à vista:** **Desfazer** e **Refazer** ficam no canto superior esquerdo em qualquer etapa e voltam um toque por vez, inclusive o primeiro ponto de uma parede. Na maquete, câmera (AR), exportar, escala, altura das paredes, cores, linhas, andares e posição têm botão próprio; com os botões escondidos, ficam os mais usados.
- Importação de imagens e páginas de PDF como referência visual para traçar plantas.
- **Cômodo medido no Scanner 3D:** vira uma planta editável com as mesmas medidas, as portas e janelas marcadas, o pé-direito e o nome, sobre uma folha com quadrados de 1 m. Pode abrir como projeto novo, pelo botão **Editar planta** do cômodo, ou substituir a planta de um andar, em Mais > Planta > **Cômodo 3D**. As paredes seguem as linhas marcadas no chão. De duas janelas uma sobre a outra, a planta fica com a primeira.
- Importação de **DXF ASCII** com entidades `LINE` e `LWPOLYLINE` de segmentos retos. Permite visualizar as camadas (layers) e escolher **uma camada** para transformá-la em paredes editáveis; também é possível usar o desenho apenas como imagem de referência.
- Para converter linhas DXF em paredes, é preciso confirmar a unidade física: mm, cm, m, polegadas ou pés. A unidade informada pelo arquivo é sugerida quando o tamanho resultante faz sentido, e o app mostra a largura e a altura do desenho para conferência. Há limite de 300 paredes por importação. Polilinhas curvas com `bulge` não são suportadas.
- Leitura da planta no próprio aparelho, sem internet, com uma rede neural treinada para o app e as regras de desenho da arquitetura: meia lua é sempre porta; em parede pintada, o vão fica onde a tinta para, com as linhas de vidro da janela ou as folhas da porta de correr. A meia lua desenhada sobre uma parede sem vão também é porta, e duas que se encontram são uma porta dupla. Os códigos **P** e **J** e tamanhos como `80x210` ou `1,51x1,21/1,00` ao lado do vão dizem o tipo e as medidas dele.
- Escala pelas medidas escritas (cotas, áreas e perímetros), quando várias concordam. Sem elas, o tamanho é estimado pelas portas e pela espessura das paredes, o app avisa, e basta informar uma medida conhecida para corrigir.
- **Mais andares:** no canto superior direito ficam os números dos andares e o botão **+ Andar**, que escaneia ou abre da galeria a planta do próximo. O app pergunta onde fica a frente da casa nas duas plantas, gira a de cima e a encaixa nas paredes de baixo; a maquete mostra todos juntos. Se a planta de cima não tem medidas escritas, o tamanho vem das paredes que coincidem; a mesma planta nos dois andares fica exatamente uma sobre a outra. Quando poucas coincidem, o andar ocupa o retângulo todo do de baixo, com as frentes juntas, e o app avisa: basta arrastar até as linhas laranja do andar de baixo ficarem no lugar. Corrigir a escala de um andar corrige também os que estão encaixados nele. Até seis andares por projeto.
- Editor de paredes com encaixe automático em cantos e paredes, alinhamento reto, pontas arrastáveis, medida exata digitada (as paredes ligadas acompanham), exclusão de qualquer parede e desfazer/refazer.
- **Áreas dos cômodos:** o app encontra os espaços fechados pelas paredes e mostra a área em m², o perímetro e o total do andar. Um toque dá o nome ao cômodo, e as pontas de parede soltas ficam marcadas em laranja. A área é medida pelas linhas das paredes, como as cotas; se as paredes foram traçadas pelo meio, a área livre é um pouco menor.
- Zoom de precisão de até 6×, deslocamento da planta com um ou dois dedos e correção manual de perspectiva para folhas planas.
- **Portas e janelas de arrastar:** o botão **+ Peças**, no canto superior direito, abre ao lado da planta a porta com dobradiça à esquerda ou à direita, a dupla, a de correr e a janela, que vão direto para a parede. Perto de uma parede a peça encaixa sozinha, corta a parede e abre para o lado em que o dedo está; ao lado de outra abertura, fica encostada nela. Segurar uma porta ou janela tira ela da parede, que volta a ficar inteira, para mudar de lugar ou retirar. Depois dá para trocar a dobradiça, o lado, o tipo e as medidas, e desfazer.
- **Maquete 3D interativa**, com rotação e zoom: paredes cortadas no topo, piso dos cômodos, vidro nas janelas e sombreado. Nenhuma parede aparece através de outra. A espessura das paredes é fixa, 14 cm. **Cores** troca entre papel, branco e azul, só na tela. Exportação no formato **OBJ**, em metros e com Y para cima, com pisos, paredes, topos e vidros em grupos separados, sem texturas ou propriedades BIM.
- Até 20 projetos locais, com criação, duplicação, renomeação, seleção e exclusão confirmada.
- **PDF com a planta desenhada:** uma folha A4 por andar, em escala padronizada (1:50, 1:100…), com paredes na espessura usada na maquete, portas (com a folha e o arco de abertura) e janelas, comprimentos, nome e área dos cômodos, barra de escala e carimbo. No fim, os quadros de áreas e de portas e janelas. Impressa em tamanho real (100%), a folha pode ser conferida com uma régua. Uma porta cujo lado de abertura não é conhecido aparece como vão livre.
- **DXF para CAD:** o projeto no formato do AutoCAD R12, aceito por praticamente todos os programas de CAD, com 1 unidade = 1 metro. Os andares ficam lado a lado e cada tipo de elemento tem sua camada: `PAREDES` (faces, com 14 cm de espessura), `PAREDES_EIXO` (linhas medidas), `PORTAS`, `JANELAS`, `MEDIDAS`, `COMODOS` e `TITULOS`. O próprio app importa as paredes de volta; portas, janelas e nomes não voltam pelo DXF, use o backup.
- Backup/restauração local em ZIP, incluindo plantas e histórico de medições.

**Limitações:** a leitura é feita para plantas em preto e branco; em planta colorida o app avisa e erra bastante. O melhor resultado é com paredes pintadas de preto e imagem nítida: em imagem pequena ou borrada, parte das portas e janelas se perde ou troca de tipo. Bancadas, varandas e móveis alinhados com as paredes às vezes viram parede. Medidas em pés e polegadas não são lidas, e paredes curvas precisam ser marcadas à mão. Confira a planta antes de usar as medidas. Converter DXF depende da seleção correta da camada e das unidades; outras linhas da camada escolhida também poderão virar paredes. Não há suporte nativo para DWG, IFC ou RVT. A maquete é esquemática, não um projeto executivo nem um modelo BIM certificado. O backup é manual, não criptografado e não possui sincronização em nuvem.

### Realidade aumentada (ARCore)
- A câmera ocupa a parte de cima, sem nada na frente. Os botões ficam embaixo e podem ser escondidos.
- **Miniatura e tamanho real:** a maquete acompanha o centro da tela e pode ser colocada em qualquer lugar, mesmo antes de o ARCore reconhecer a mesa ou o chão; nesse caso, basta acertar a altura depois. Depois de colocada, ela fica presa ao lugar, inclusive quando a câmera aponta para outro lado. Um dedo a arrasta e dois dedos giram e mudam o tamanho; **Tamanho**, **Altura**, **Girar** e **Mover** fazem o ajuste fino com − e +. Em **Tamanho real** (1:1), a construção começa no ponto escolhido, à frente da pessoa, para ser vista no terreno. O ARCore acompanha o lugar pela câmera, sem GPS: ao andar muitos metros a posição pode variar um pouco, e ela não fica guardada quando a tela é fechada.
- **Folha impressa:** tenta reconhecer a planta impressa e mostrar a maquete exatamente sobre o desenho do andar aberto, com os andares de cima, a partir da largura informada da folha.
- Diz o que falta para a câmera reconhecer o lugar e avisa quando a imagem da planta tem poucos detalhes.

**Limitação:** é uma função experimental, disponível apenas em aparelhos compatíveis com ARCore. A precisão da âncora, o reconhecimento da impressão e a estabilidade ainda precisam de validação em aparelho físico. A visualização não representa aferição de obra.

### Scanner 3D ao vivo — objeto com tamanho real
- Aponte para um objeto apoiado no chão ou na mesa e dê a volta nele. O app separa o objeto da superfície e dos vizinhos e mostra comprimento, largura e altura ao vivo, em centímetros inteiros.
- Um anel mostra quais dos 12 lados já foram filmados. É possível concluir a partir de 6 lados.
- Usa a profundidade bruta do ARCore, sem exigir LiDAR. Cada ponto só é aceito depois de ser visto de pelo menos três posições.
- O objeto e a superfície que o apoia também só são aceitos quando pontos confiáveis, vistos de posições diferentes, concordam. Uma mesa lisa que o ARCore não reconhece é encontrada por esses pontos, em vez de o chão ser usado no lugar dela.
- Até 30 objetos salvos no aparelho, com prévia 3D colorida e exportação dos pontos em **PLY**, em metros.

**Limitações:** requer ARCore com suporte a profundidade. Objetos encostados em outros ou na parede são medidos juntos. Vidro, espelhos, metal brilhante, superfícies lisas e objetos com menos de 3 cm de altura falham. O resultado é uma nuvem de pontos, ainda sem superfície fechada. A precisão precisa ser validada em celulares físicos. O backup geral do Modo Arquiteto não inclui esses objetos.

### Scanner 3D ao vivo — cômodo
- Marque o primeiro canto no chão, suba a mira até o teto para medir a altura e siga marcando os cantos até voltar ao primeiro. Cada parede mostra o comprimento ao vivo.
- Os móveis não entram na medida: a mira é cruzada só com o chão e com o teto. Um canto do chão tapado por um móvel é marcado no teto, e o ângulo entre as paredes aparece ao vivo.
- **Portas e janelas:** com o cômodo fechado, mire em um canto da abertura e toque em **Marcar**, depois no canto oposto, na diagonal. O que chega ao chão é porta; o resto é janela. A área das paredes desconta as aberturas.
- O app calcula área do piso, altura, perímetro, área das paredes e volume, e mostra a planta com medidas e o modelo 3D. Informa também a diferença encontrada ao voltar ao primeiro canto.
- Usa o rastreamento e a superfície do chão do ARCore; não exige suporte a profundidade. O chão só é aceito quando pontos confiáveis, vistos de posições diferentes, confirmam a altura dele, porque um chão errado mudaria a escala de todo o cômodo. Até 30 cômodos salvos no aparelho.

**Limitações:** supõe paredes verticais, piso e teto planos. O primeiro canto precisa estar à vista no chão. A precisão precisa ser validada com trena em celulares físicos. O backup geral do Modo Arquiteto não inclui esses cômodos.

### Scanner 3D — fotografias e reconstrução
- Captura guiada de **20 posições** (12 fotografias horizontais e 8 elevadas) por objeto, com câmera ou galeria.
- Até oito sessões locais; permite trocar fotografias, acompanhar o progresso e renomear ou excluir sessões.
- Exportação e importação de **cada sessão** em ZIP independente, com validação de integridade SHA-256.
- Análise offline e aproximada de exposição, detalhes/contraste e possíveis fotografias muito semelhantes.
- Comparação de pontos visuais entre fotos por descritores binários e RANSAC 2D; verificação experimental de coerência epipolar entre imagens.

- Reconstrução offline por correspondências ORB, com uma segunda tentativa usando realce de contraste quando a extração original é insuficiente, matriz essencial, recuperação de pose, triangulação e alinhamento progressivo das fotografias. Refina cada ponto contra todas as câmeras que o observam e remove observações inconsistentes antes de criar a superfície. A superfície parcial pode ser girada na prévia e exportada como OBJ.
- O campo de visão horizontal informado configura a câmera estimada. O modelo tem escala proporcional, depende da sobreposição e textura do objeto e pode conter lacunas. As dimensões físicas exigem calibração externa. Fotografias insuficientes ou inconsistentes geram uma orientação para refazer a captura.
- O modelo salvo acompanha as fotografias que o originaram. Alterar as fotos exige reconstruí-lo. O ZIP preserva as fotos para reconstrução posterior.

### Contagem de peças
- Conta com a câmera em movimento qualquer tipo de peça e marca cada uma com o contorno e um número, sem nada para ajustar. Uma IA gratuita (MobileSAM, 28 MB, dentro do app) pergunta à imagem o que há em cada ponto; o app escolhe, entre as respostas, o que é uma peça inteira, o que é parte dela e o que é um grupo de peças encostadas. Nada é enviado pela internet.
- As marcas aparecem aos poucos e acompanham a câmera. O app só olha de novo quando a câmera vai para outra parte da mesa ou quando uma peça é posta ou tirada. A quantidade é confirmada quando olhar mais não muda o resultado; **Nova leitura** volta a contar tudo.
- Tocar em uma peça conta só as de mesmo formato, tamanho e cor. O tamanho acompanha a câmera quando ela se aproxima. Tocar em algo que não foi marcado faz o app olhar primeiro para aquele ponto.
- Enquanto a IA carrega, e em aparelhos que não conseguem usá-la, as peças são achadas pelo contraste com a mesa, cuja cor é aprendida em cada parte da imagem.
- Peças cortadas pela borda da imagem não entram na contagem. Peças empilhadas, da mesma cor da mesa ou muito pequenas na imagem podem faltar, e desenhos ou emendas da mesa podem ser marcados.
- **Conferir foto** permite adicionar e remover marcações antes de salvar. A identificação continua aproximada e depende da imagem; não recupera peças ocultas.
- Acerto medido em fotos comuns, com objetos e fundos variados, no computador: nas 34 usadas para ajustar as regras, 320 de 333 peças e 4 marcas a mais (o contador anterior achava 168, com 46 a mais); em outras 22, mais difíceis, 220 de 248 e 31 marcas a mais. Falta medir no celular.

### Versão Pro
Modelo comercial: versão básica gratuita e um único **Pro Completo**, com preço previsto de **R$ 129,90**, em pagamento único. A integração de compra, confirmação de entrega, validação de recibo assinado, restauração e controle de acesso está implementada com Google Play Billing. **A venda depende da configuração real do produto, chave pública e publicação na Play Console.** O preço mostrado vem da loja; não há assinatura. Sem configuração de venda, as ferramentas permanecem liberadas para testes, sem simular compra. Consulte [PLAY_BILLING.md](docs/PLAY_BILLING.md).

## Tecnologias e compilação

- Android Gradle Plugin **9.2.1**; Gradle **9.4.1**; Kotlin embutido no AGP; Jetpack Compose BOM **2026.09.00**.
- CameraX **1.6.2**, ARCore, OpenCV **4.13.0**, LiteRT **1.4.2**, OpenGL ES 2.0 e Java **17**.
- Modelos de IA, origem e licença: [`app/src/main/assets/models`](app/src/main/assets/models/README.md).
- `compileSdk 37`, `targetSdk 36`, `minSdk 30`.

No Android Studio, abra a pasta do projeto, instale o Android SDK 37 e sincronize o Gradle.

Compilação e testes pela linha de comando:

```bash
gradle :app:assembleDebug :app:testDebugUnitTest
```

O GitHub Actions executa a compilação e os testes automatizados a cada atualização pertinente.

## Armazenamento, segurança e validação

- Os projetos, fotos e resultados ficam no aparelho. Não há upload obrigatório, login ou serviço pago de processamento.
- [Política de privacidade](docs/PRIVACIDADE.md), também acessível no app em **Ferramentas e ajustes**.
- Os arquivos ZIP de backup **não são criptografados** e devem ser armazenados em local seguro.
- Projetos, histórico e sessões do Scanner usam documentos versionados em SQLite com migração automática das preferências anteriores. Projetos e histórico são restaurados em uma única transação; uma falha preserva os dois conjuntos anteriores. Fotografias usam gravação atômica. A migração não apaga os dados originais.
- Testes automatizados **não substituem testes em celular real**: ainda é necessário validar câmera, importação PDF/DXF, contornos, níveis de tanque, AR, ZIP, PDF, OBJ, desempenho e consumo de memória.
- As medições do aplicativo são estimativas e **não substituem laudos técnicos, certificações, medições fiscais ou levantamentos profissionais**.

## Próximas etapas

1. Evoluir o contorno aproximado no vídeo ao vivo para rastreamento mais estável, com calibração dinâmica ou profundidade confiável antes de mostrar medidas físicas.
2. Melhorias na importação e identificação de paredes e aberturas de plantas, com suporte progressivo a outros formatos arquitetônicos.
3. Validar a reconstrução do Scanner 3D com fotografias reais e melhorar a calibração e a densidade das superfícies.
4. Validar migração e restauração com projetos reais de aparelhos usados anteriormente.
5. Configurar o Pro Completo na Play Console e validar compras pela faixa interna da loja; conferir a contagem assistida com peças reais rotacionadas ou encostadas.
