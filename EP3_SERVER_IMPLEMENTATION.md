# Implementação da EP3 — Server-side (`GaragemDoTiaoServidor`)

## 1. Resumo das alterações realizadas

O servidor TCP/JSON (`GaragemDoTiaoServidor`) foi evoluído para atender integralmente aos requisitos funcionais, não funcionais, contratuais, de segurança, persistência, concorrência e interface gráfica definidos para a **EP3** na planilha `Protocolo de Troca de Mensagens.xlsx` (abas `StatusCode`, `Models`, `EP-1 Protocolo`, `EP-2 Protocolo` e `EP-3 Protocolo`) e no documento `Requisitos Funcionais e Não Funcionais.pdf`.

Principais entregas:

- **Validações globais de requisição JSON** antes do roteamento de qualquer operação;
- **Novas operações da EP3**: `getavailability`, `entervehicle`, `exitvehicle`, `readusers` e `readvehicles`;
- **Revisão das operações evoluídas na EP3**: `findvehicle` (inclusão de `ticketId`, `entryTime` e distinção de erros 400/404) e `updatevaga` (exclusiva de `admin`, remoção de vínculo manual de `licensePlate` e bloqueio de marcação manual como `ocupada`);
- **Revisão das operações da EP1 e EP2**: padronização de autenticação/autorização (`401`), erros internos (`500`), validação estrita de tipos (`int`/`string`/placa 7 alfanuméricos), atomicidade em `deleteuser`/`deletevehicle`/`updatevehicle`/`deletevaga` e proteção contra condições de corrida;
- **Entidade e persistência de `Ticket`**: criação do modelo `Ticket`, `TicketDAO`, tabela `ticket` em `database/GaragemDoTiao.sql` e migração automática não-destrutiva em `BancoDados.inicializarSchema()`;
- **Concorrência e consistência**: substituição de travas por instância por lock global compartilhado (`ProtocolUtils.OPERATION_LOCK`) aliado a transações JDBC com `SELECT ... FOR UPDATE`, thread-safety em `Session` e índice `UNIQUE` em `vaga.license_plate`;
- **Interface gráfica do servidor (`HomeWindow`)**: adição de painel de logs em tempo real (requisições, respostas, eventos `[CLIENTE]` de login/logout e erros com mascaramento de senhas e tokens), aba de **Sessões Ativas**, aba de **Tickets** e adequação dos diálogos de `updatevaga` e `findvehicle`;
- **Testes automatizados**: criação de suíte unitária (`ProtocolUtilsUnitTest`) e suítes de integração (`EP3ServerIntegrationTest` e `EP3TcpIntegrationTest`) cobrindo todos os cenários da EP3, concorrência, falhas de persistência e regressão da EP1/EP2.

---

## 2. Matriz de implementação (análise inicial vs. resultado)

| Operação ou requisito | Situação anterior | Alteração realizada | Arquivos envolvidos |
|---|---|---|---|
| Validações globais JSON (EP-3) | Parcial/incorreta (retornava 400 genérico até para método inexistente e não validava `data` globalmente) | Implementado parsing estrito (`JsonReader.setLenient(false)`) validando requisição vazia, JSON malformado, `method`, objeto `data` e método inexistente (`404`) | `src/service/ClientService.java`, `src/service/ProtocolUtils.java` |
| Modelo e persistência `Ticket` | Inexistente | Criados entidade `Ticket`, `TicketDAO`, tabela `ticket` no SQL e migração não-destrutiva na inicialização | `src/entities/Ticket.java`, `src/dao/TicketDAO.java`, `src/dao/BancoDados.java`, `database/GaragemDoTiao.sql` |
| `getavailability` | Inexistente | Implementada consulta agrupada por andar (`floor`) com `totalSpots`, `availableSpots`, `availableEletrico` e `availableCombustao` | `src/service/VagaService.java`, `src/service/ClientService.java` |
| `entervehicle` | Inexistente | Implementada entrada exclusiva `user` com seleção por prioridade (andar -> letras -> número) e transação atômica vaga + ticket | `src/service/ParkingService.java`, `src/dao/VagaDAO.java`, `src/dao/TicketDAO.java`, `src/service/ClientService.java` |
| `exitvehicle` | Inexistente | Implementada saída (`user` próprios / `admin` qualquer) com cálculo de `exitTime` e tarifa no servidor e arquivamento atômico do ticket | `src/service/ParkingService.java`, `src/dao/VagaDAO.java`, `src/dao/TicketDAO.java`, `src/service/ClientService.java` |
| `findvehicle` | Implementado (EP-2) | Retorno atualizado com `ticketId` e `entryTime`, validação de placa (`400`) e separação entre veículo inexistente/alheio e não estacionado (`404`) | `src/service/VagaService.java`, `src/dao/TicketDAO.java` |
| `updatevaga` | Implementado (EP-2) | Adequado à EP-3: exclusivo `admin`, sem vínculo de `licensePlate`, sem status `ocupada` manual, exige >=1 campo (`newSpotName`/`floor`/`status`), bloqueia vaga ocupada (`409`) | `src/service/VagaService.java`, `src/gui/HomeWindow.java` |
| `readusers` | Inexistente | Implementada listagem exclusiva `admin` expondo apenas `name`, `username`, `role`; corrigida propagação de `SQLException` em `UserDAO.getAllUsers()` | `src/service/UserService.java`, `src/dao/UserDAO.java`, `src/service/ClientService.java` |
| `readvehicles` | Inexistente | Implementada listagem exclusiva `admin` de todos os veículos sem expor `ownerUsername` | `src/service/VehicleService.java`, `src/service/ClientService.java` |
| Propriedade de veículos (`ownerUsername`) | Parcial (campo nomeado `username` em `Vehicle`) | Campo interno padronizado como `ownerUsername` em `Vehicle` (persistido na coluna existente `veiculo.username` para compatibilidade) | `src/entities/Vehicle.java`, `src/dao/VehicleDAO.java`, `src/service/VehicleService.java` |
| Autenticação, autorização e sessões | Parcial (mensagens antigas e `Session.logout` removia todas as sessões do usuário) | Padronizada mensagem 401 de sessão inválida, diferenciados erros 401 de permissão, padronizado 500, corrigido `Session.logout(token)` e thread-safety de `Session` | `src/entities/Session.java`, `src/service/UserService.java`, `src/service/ProtocolUtils.java` |
| Concorrência e atomicidade | Insuficiente (`synchronized` em instâncias por conexão TCP) | Lock compartilhado `ProtocolUtils.OPERATION_LOCK`, transações JDBC com `FOR UPDATE` e `UNIQUE KEY` em `vaga.license_plate` | `src/service/ProtocolUtils.java`, `src/service/ParkingService.java`, `src/service/VagaService.java`, `src/service/VehicleService.java`, `src/service/UserService.java`, `database/GaragemDoTiao.sql` |
| GUI e logs do servidor | Parcial (sem logs em tempo real, sem abas de sessões/tickets, diálogo `updatevaga` antigo) | Adicionado painel de logs em tempo real (com mascaramento), abas `Sessões Ativas` e `Tickets`, indicador de sessões ativas e atualização de diálogos | `src/gui/HomeWindow.java`, `src/service/ClientService.java`, `src/service/ServerService.java` |

---

## 3. Arquivos criados e alterados

### Arquivos criados
- `src/entities/Ticket.java` — Modelo de dados `Ticket`.
- `src/dao/TicketDAO.java` — Camada de persistência JDBC transacional para tickets ativos e arquivados.
- `src/service/ProtocolUtils.java` — Utilitários centralizados de resposta JSON, lock global, validações estritas, ordenação de vagas, cálculo de tarifa e sanitização de logs.
- `src/service/ParkingService.java` — Regras de negócio atômicas de `entervehicle`, `exitvehicle` e carga de tickets.
- `test/testutil/InMemoryGarageJdbcDriver.java` — Driver JDBC em memória (exclusivo para testes) com transações (`commit`/`rollback`), restrições `UNIQUE` e injeção de falhas.
- `test/service/ProtocolUtilsUnitTest.java` — Testes unitários de tarifa, ordenação de vagas, validação de placa/inteiros, sanitização de logs e logout por token.
- `test/service/EP3ServerIntegrationTest.java` — Suíte de integração completa executando `ClientService` + serviços + DAOs + concorrência + rollback + regressão EP-1/EP-2.
- `test/service/EP3TcpIntegrationTest.java` — Subclasse que executa toda a suíte sobre conexões TCP reais (`ServerSocket` + 1 `Socket` por requisição).
- `EP3_SERVER_IMPLEMENTATION.md` — Esta documentação técnica.

### Arquivos alterados
- `database/GaragemDoTiao.sql` — Adicionada tabela `ticket` e `UNIQUE KEY uq_vaga_license_plate` em `vaga`.
- `src/dao/BancoDados.java` — Adicionada inicialização/migração não-destrutiva de schema (`inicializarSchema()`) e suporte a configuração de caminho de propriedades.
- `src/dao/UserDAO.java` — Adicionadas sobrecargas transacionais (`Connection`), propagação adequada de `SQLException` em `getAllUsers()` e `getAllSessionUsers()`.
- `src/dao/VagaDAO.java` — Adicionadas consultas com `FOR UPDATE` e operações transacionais `occupyVaga` / `releaseVagaByLicensePlate`.
- `src/dao/VehicleDAO.java` — Mapeamento explícito para `ownerUsername` e sobrecargas transacionais com `FOR UPDATE`.
- `src/entities/Vehicle.java` — Campo renomeado internamente para `ownerUsername` (mantendo getters/setters compatíveis).
- `src/entities/Session.java` — Sincronização thread-safe, inclusão da lista de `tickets` e correção de `logout(token)` para remover apenas o token informado.
- `src/service/SessionService.java` — Inclusão de `getAllSessionUsers()` e `getAllTickets()`.
- `src/service/ServerService.java` — Chamada a `BancoDados.inicializarSchema()`, getters auxiliares para porta/estado e envio de logs à GUI.
- `src/service/ClientService.java` — Validações globais JSON da EP3, UTF-8 explícito, roteamento completo das 22 operações, logs sanitizados `[SERVIDOR]` / `[CLIENTE]` / `[ERRO]` e atualização da GUI.
- `src/service/UserService.java` — Novo método `readUsers`, padronização de mensagens 401/500, exclusão transacional de usuário verificando vagas e tickets ativos, regex corrigida de `name`.
- `src/service/VagaService.java` — Novo método `getAvailability`, atualização de `updateVaga` e `findVehicle` conforme EP3, validação estrita de inteiros e atomicidade.
- `src/service/VehicleService.java` — Novo método `readVehicles`, validação de placa alfanumérica (7 chars), verificação de ticket ativo em `updateVehicle`/`deleteVehicle` e tratamento de duplicidade concorrente (`409`).
- `src/gui/HomeWindow.java` — Painel de logs em tempo real, abas `Sessões Ativas` e `Tickets`, contador de sessões no cabeçalho, adequação do diálogo `updatevaga` e correção de `model == null` em `acaoLocalizarVeiculo`.

---

## 4. Alterações nos modelos de dados e persistência

### Modelo `Ticket` (tabela `ticket`)
| Campo Java | Coluna MySQL | Tipo SQL | Observações |
|---|---|---|---|
| `ticketId` | `ticket_id` | `varchar(36) PK` | UUID gerado pelo servidor |
| `licensePlate` | `license_plate` | `varchar(7) NOT NULL` | Snapshot da placa (sem FK em cascata para preservar histórico) |
| `spotName` | `spot_name` | `varchar(4) NOT NULL` | Snapshot do nome da vaga no momento da entrada (imutável após arquivamento) |
| `floor` | `floor` | `int(11) NOT NULL` | Andar da vaga ocupada |
| `type` | `type` | `enum('eletrico','combustao') NOT NULL` | Tipo da vaga/veículo |
| `entryTime` | `entry_time` | `varchar(19) NOT NULL` | ISO 8601 (`yyyy-MM-ddTHH:mm:ss`) |
| `exitTime` | `exit_time` | `varchar(19) NULL` | ISO 8601 ou `null` enquanto ativo |
| `durationMinutes` | `duration_minutes` | `int(11) NULL` | Minutos inteiros ou `null` enquanto ativo |
| `amount` | `amount` | `decimal(10,2) NULL` | Valor em R$ (2 casas decimais) ou `null` enquanto ativo |
| `isActive` | `is_active` | `tinyint(1) NOT NULL DEFAULT 1` | `true` (ativo) / `false` (arquivado) |

### Garantias de persistência e compatibilidade
- **Preservação de registros existentes**: `BancoDados.inicializarSchema()` executa apenas `CREATE TABLE IF NOT EXISTS ticket` e verifica via `information_schema.statistics` antes de adicionar `UNIQUE KEY uq_vaga_license_plate` em `vaga(license_plate)`. Nenhuma tabela ou dado existente é apagado ou truncado.
- **`ownerUsername` em `Vehicle`**: A entidade utiliza `ownerUsername` (obrigatório, interno, derivado exclusivamente do token autenticado e nunca exposto/aceito no protocolo). A persistência mantém a coluna existente `veiculo.username` (`NOT NULL`, `FK ON DELETE CASCADE` para `usuario.username`) para preservar integralmente bases já populadas na EP2.
- **Imutabilidade de tickets arquivados**: Como `ticket` armazena snapshots sem `ON UPDATE CASCADE` nem `ON DELETE CASCADE`, renomear ou excluir vagas livres, ou remover veículos/usuários após a saída, **não altera nem apaga** tickets encerrados.

---

## 5. Métodos e contratos de comunicação (EP-3)

### 5.1. Validações globais do servidor (antes de qualquer operação)
| Cenário | `statusCode` | `message` | `data` |
|---|---|---|---|
| String nula, vazia ou apenas espaços | `400` | `Requisição vazia` | `null` |
| JSON inválido / sintaxe quebrada / raiz não-objeto | `400` | `JSON malformado` | `null` |
| `method` ausente, `null`, não-string ou vazio | `400` | `Método não informado` | `null` |
| `data` ausente, `null` ou não é objeto JSON | `400` | `O objeto data é obrigatório na requisição.` | `null` |
| `method` inexistente (ou fora de lowercase) | `404` | `Método não encontrado` | `null` |

### 5.2. Operações novas e alteradas na EP-3

- **`getavailability`** (`user` e `admin`)
  - Req: `{"method":"getavailability","data":{"token":"..."}}`
  - Res `200`: `{"statusCode":200,"message":"Vagas obtidas com sucesso","data":[{"floor":1,"totalSpots":10,"availableSpots":4,"availableEletrico":1,"availableCombustao":3}]}` (retorna `data: []` quando não há vagas cadastradas; informa na `message` quando não há vagas cadastradas ou disponíveis).
- **`entervehicle`** (`user` apenas)
  - Req: `{"method":"entervehicle","data":{"token":"...","licensePlate":"ABC1D23"}}`
  - Res `201`: `{"statusCode":201,"message":"Entrada registrada com sucesso","data":{"ticketId":"...","licensePlate":"ABC1D23","spotName":"A3","floor":1,"type":"combustao","entryTime":"2026-11-16T14:05:00"}}`
  - Erros: `400` campos/placa inválida, `401` sessão inválida / apenas usuários, `404` veículo não encontrado/alheio, `409` já estacionado / estacionamento lotado / sem vagas elétricas / sem vagas combustão, `500` erro interno.
- **`exitvehicle`** (`user` próprios / `admin` qualquer)
  - Req: `{"method":"exitvehicle","data":{"token":"...","licensePlate":"ABC1D23","durationMinutes":70}}`
  - Res `200`: `{"statusCode":200,"message":"Saída registrada com sucesso","data":{"ticketId":"...","licensePlate":"ABC1D23","spotName":"A3","floor":1,"entryTime":"...","exitTime":"...","durationMinutes":70,"amount":10.00}}`
  - Erros: `400` campos/placa/duração `<= 0`, `401` sessão inválida, `404` veículo não encontrado/alheio ou não estacionado, `500` erro interno.
- **`findvehicle`** (`user` próprios / `admin` qualquer — atualizado)
  - Req: `{"method":"findvehicle","data":{"token":"...","licensePlate":"ABC1D23"}}`
  - Res `200`: `{"statusCode":200,"message":"Veículo localizado com sucesso","data":{"floor":1,"spotName":"A3","status":"ocupada","ticketId":"...","entryTime":"..."}}`
  - Erros: `400` campos/placa inválida, `401` sessão inválida, `404` veículo não encontrado/alheio (`"Veículo não encontrado. Verifique a placa informada."`) ou cadastrado mas não estacionado (`"O veículo não está estacionado."`).
- **`updatevaga`** (`admin` apenas — atualizado)
  - Req: `{"method":"updatevaga","data":{"token":"...","spotName":"A","newSpotName":"B","floor":1,"status":"fora_de_servico"}}` (`newSpotName`, `floor`, `status` opcionais; pelo menos um obrigatório; `licensePlate` proibido).
  - Res `200`: `{"statusCode":200,"message":"Vaga atualizada com sucesso","data":null}`
  - Erros: `400` campos inválidos / nenhuma alteração / tentativa de marcar `ocupada` manualmente, `401` sessão inválida / somente administradores, `404` vaga não encontrada, `409` nome duplicado / vaga ocupada, `500` erro interno.
- **`readusers`** (`admin` apenas)
  - Req: `{"method":"readusers","data":{"token":"..."}}`
  - Res `200`: `{"statusCode":200,"message":"Usuários obtidos com sucesso","data":[{"name":"...","username":"...","role":"..."}]}` (ou `[]`).
- **`readvehicles`** (`admin` apenas)
  - Req: `{"method":"readvehicles","data":{"token":"..."}}`
  - Res `200`: `{"statusCode":200,"message":"Veículos obtidos com sucesso","data":[{"brand":"...","model":"...","type":"...","licensePlate":"..."}]}` (ou `[]`).

---

## 6. Regras de negócio implementadas

1. **Prioridade automática de seleção de vaga (`entervehicle`)**:
   - 1º critério: menor número de `floor`;
   - 2º critério: ordem alfabética (A–Z) do prefixo de letras de `spotName`;
   - 3º critério: desempate numérico crescente (ex.: `A2` antes de `A10`, `AAA1` antes de `AAA2`).
2. **Tabela de cobrança (`exitvehicle`)**:
   - `1` a `15` minutos: `R$ 0,00`;
   - `16` a `60` minutos: `R$ 5,00`;
   - Acima de `60` minutos: `R$ 5,00` por hora iniciada (`ceil(durationMinutes / 60) * 5.00`).
3. **Diferenciação de lotação (`entervehicle`)**:
   - Se não houver nenhuma vaga `disponivel` em todo o estacionamento -> `409` `"Estacionamento lotado. Não há vagas disponíveis no momento."`;
   - Se houver vagas disponíveis apenas do outro tipo -> `409` `"Não há vagas disponíveis para veículos elétricos."` ou `"Não há vagas disponíveis para veículos a combustão."`.
4. **Cálculo de `exitTime`**: `entryTime + durationMinutes` em ISO 8601 (`yyyy-MM-ddTHH:mm:ss`), calculado integralmente no servidor.
5. **Proteção de integridade**: vagas ocupadas não podem ser alteradas nem excluídas; veículos estacionados não podem ser excluídos nem ter seu `type` alterado (alterações de `brand`/`model` continuam permitidas); usuários com veículos estacionados não podem ser excluídos.

---

## 7. Matriz de permissões

| Método | `user` | `admin` | Mensagem `401` sem permissão |
|---|---|---|---|
| `getavailability` | Sim | Sim | — |
| `entervehicle` | Sim (próprios) | Não | `Operação permitida apenas para usuários.` |
| `exitvehicle` | Próprios | Qualquer veículo | — (veículo alheio retorna `404` para `user`) |
| `findvehicle` | Próprios | Qualquer veículo | — (veículo alheio retorna `404` para `user`) |
| `updatevaga` | Não | Sim | `Operação permitida somente a administradores` |
| `readusers` | Não | Sim | `Operação permitida apenas para administradores.` |
| `readvehicles` | Não | Sim | `Operação permitida somente a administradores.` |
| `createvehicle` | Sim | Não | `Operação não autorizada. Apenas usuários comuns podem cadastrar veículos.` |
| `getvehicles` | Sim (próprios) | Não | `Operação não autorizada. Apenas usuários comuns podem consultar veículos próprios.` |
| `getvehicle` | Próprios | Qualquer veículo | — (veículo alheio retorna `404` para `user`) |
| `updatevehicle` | Próprios | Não | `Operação não autorizada. Apenas usuários comuns podem atualizar veículos.` |
| `deletevehicle` | Próprios | Qualquer veículo | — (veículo alheio retorna `404` para `user`) |

Qualquer token inválido, expirado ou encerrado retorna `401` com `"Sessão inválida ou expirada. Faça login novamente."`, mantendo-se distinto dos erros `401` de permissão insuficiente (que não devem encerrar a sessão do cliente).

---

## 8. Testes executados e resultados reais

Compilação executada com JDK 24 (`javac --release 22 -encoding UTF-8`): **sucesso sem erros nem avisos** para todos os arquivos em `src/` e `test/`.

Execução da suíte JUnit 5 (`ProtocolUtilsUnitTest`, `EP3ServerIntegrationTest` e `EP3TcpIntegrationTest`):

- **`ProtocolUtilsUnitTest`**: **6/6 aprovados**
  - `testParkingFeeBoundaries()` — PASSED (`1, 10, 15, 16, 60, 61, 70, 120, 121, 180, 181` min e exceção para `0` e `-10`)
  - `testSpotAllocationPriorityOrdering()` — PASSED (`1:A < 1:A1 < 1:A2 < 1:A10 < 1:AAA1 < 1:AAA2 < 1:AAB1 < 1:B1 < 2:A1`)
  - `testLicensePlateValidation()` — PASSED
  - `testStrictIntParsing()` — PASSED
  - `testLogSanitizationMasksSecrets()` — PASSED
  - `testSessionLogoutRemovesOnlySpecificToken()` — PASSED
- **`EP3ServerIntegrationTest`** (executa 100% do pipeline `ClientService.run()` + Services + DAOs + transações + concorrência sobre `InMemoryGarageJdbcDriver`): **8/8 aprovados**
  - `testGlobalJsonValidations()` — PASSED
  - `testReadUsersAndReadVehiclesAndUserIsolation()` — PASSED
  - `testGetAvailabilityAndFullParkingLifecycle()` — PASSED
  - `testFullParkingAndCombustionUnavailableErrors()` — PASSED
  - `testUpdateVagaEp3RulesAndParkedProtections()` — PASSED
  - `testPersistenceAcrossRestartAndRollbackOnFailure()` — PASSED
  - `testConcurrentEntriesExitsAndDuplicatePlateCreation()` — PASSED
  - `testEp1AndEp2Regression()` — PASSED
- **`EP3TcpIntegrationTest`** (mesmos 8 cenários via `Socket("127.0.0.1", port)` TCP real): **8/8 ignorados por premissa (`ABORTED`) no ambiente sandbox**, pois o sandbox bloqueia conexões TCP loopback (`SocketException: Permission denied: connect`). A suíte está pronta para execução integral via JUnit 5 no Eclipse ou terminal local fora do sandbox.

---

## 9. Divergências encontradas na documentação e decisões técnicas

1. **Mensagem de sessão inválida (PDF p.5 vs. PDF p.18 e aba EP-3)**:
   - A tabela de `register` na p.5 do PDF citava `"Sessão expirada ou encerrada."`, enquanto a p.18 do PDF e todas as operações da aba `EP-3 Protocolo` padronizam `"Sessão inválida ou expirada. Faça login novamente."`.
   - **Decisão**: Adotado `"Sessão inválida ou expirada. Faça login novamente."` em todo o servidor, conforme a especificação mais recente da EP-3 e a regra global de autenticação (PDF p.18).
2. **Pontuação nas mensagens `401` de permissão de `admin`**:
   - Na aba `EP-3 Protocolo`: `updatevaga` usa `"Operação permitida somente a administradores"` (sem ponto final); `readusers` usa `"Operação permitida apenas para administradores."` (com ponto final e `"apenas para"`); `readvehicles` usa `"Operação permitida somente a administradores."` (com ponto final na planilha, sem ponto no PDF p.9).
   - **Decisão**: Seguida rigorosamente a redação exata da planilha `EP-3 Protocolo` para cada operação.
3. **Mensagem de `getavailability` quando sem vagas cadastradas ou disponíveis**:
   - A planilha mostra `"Vagas obtidas com sucesso"` no exemplo principal e `data: []` quando vazio, enquanto o PDF p.11 solicita informar no campo `message` caso não haja vagas cadastradas ou disponíveis.
   - **Decisão**: Mantido `statusCode: 200` com `data: []` e `"Não há vagas cadastradas no momento."` quando não há vagas; `statusCode: 200` com os andares zerados e `"Não há vagas disponíveis no momento."` quando todas estão ocupadas/fora de serviço; e `"Vagas obtidas com sucesso"` quando há vagas disponíveis.
4. **Mensagem de sucesso do `login` (EP-1)**:
   - A aba `EP-1 Protocolo` lista `"Sucesso no Login"`, enquanto o exemplo de log do PDF p.19 e o código anterior usam `"Login realizado com sucesso"`.
   - **Decisão**: Preservado `"Login realizado com sucesso"` para não introduzir quebra desnecessária na EP-1 já existente.
5. **Ausência de `Model` de `Ticket` na aba `Models` da planilha**:
   - A aba `Models` da planilha ainda não listava `Ticket`, que foi detalhado completamente nas páginas 12–15 do PDF e nos payloads da aba `EP-3 Protocolo`.
   - **Decisão**: Implementado conforme o modelo `Ticket` do PDF p.15 e os contratos da aba `EP-3 Protocolo`.

---

## 10. Limitações ou pendências identificadas

- **Validação direta contra instância MySQL/XAMPP em execução**: devido à restrição de rede do ambiente sandbox, os testes automatizados foram executados contra o driver JDBC transacional em memória (`InMemoryGarageJdbcDriver`). Recomenda-se rodar `BancoDadosTest` e `EP3TcpIntegrationTest` no Eclipse com o serviço MySQL do XAMPP ativo (ou importar o arquivo atualizado `database/GaragemDoTiao.sql`, embora `BancoDados.inicializarSchema()` já crie a tabela `ticket` automaticamente na inicialização).
- **Renderização visual da GUI Swing**: `HomeWindow` foi compilada e validada estaticamente; recomenda-se uma abertura visual rápida no ambiente desktop para conferir o dimensionamento do `JSplitPane` na resolução desejada.

---

## 11. Alterações incompatíveis com versões anteriores do protocolo (Breaking Changes da EP-2 -> EP-3)

1. **`updatevaga` não aceita mais `licensePlate` nem `status: "ocupada"` nem alteração de `type`**, e agora é **exclusiva de `admin`** (usuários comuns recebem `401`). Ocupação e liberação de vagas agora ocorrem exclusivamente via `entervehicle` e `exitvehicle`.
2. **`findvehicle` passou a retornar 5 campos em `data`** (`floor`, `spotName`, `status`, `ticketId`, `entryTime`) e mensagem acentuada (`"Veículo localizado com sucesso"`), além de diferenciar `400` placa inválida, `404` veículo não encontrado/alheio e `404` veículo não estacionado.
3. **Validações globais de JSON** alteraram retornos de erro de protocolo: método inexistente agora retorna **`404` `"Método não encontrado"`** (antes retornava `400`), e erros estruturais possuem mensagens específicas (`"Requisição vazia"`, `"JSON malformado"`, `"Método não informado"`, `"O objeto data é obrigatório na requisição."`).
4. **Mensagem padronizada de sessão inválida (`401`)** mudou de `"Sessão expirada ou encerrada."` para `"Sessão inválida ou expirada. Faça login novamente."`, e erro interno (`500`) para `"Erro interno do servidor. Tente novamente mais tarde."`.

---

## 12. Próximos passos necessários para a implementação Client-side

> **Nota**: Nenhuma alteração foi feita no projeto cliente nesta etapa. Abaixo estão todos os ajustes necessários para a etapa client-side.

### 12.1. Novos modelos no cliente
- **`AvailabilityItem` / `FloorAvailability`**: `int floor`, `int totalSpots`, `int availableSpots`, `int availableEletrico`, `int availableCombustao`.
- **`Ticket` / `ParkingEntryResponse` / `ParkingExitResponse`**: `String ticketId`, `String licensePlate`, `String spotName`, `int floor`, `String type`, `String entryTime`, `String exitTime`, `Integer durationMinutes`, `Double/BigDecimal amount`.
- **`VehicleLocationResponse` (`findvehicle`)**: adicionar `String ticketId` e `String entryTime` ao modelo existente.

### 12.2. Novas requisições JSON a implementar no cliente
- `getavailability`: enviar `{"method":"getavailability","data":{"token":"..."}}` -> ler `data` como lista de disponibilidade por andar (`[]` se vazio).
- `entervehicle` (apenas perfil `user`): enviar `{"method":"entervehicle","data":{"token":"...","licensePlate":"..."}}` -> exibir comprovante/ticket com `ticketId`, `spotName`, `floor`, `type` e `entryTime` (formatando data/hora separadamente na UI a partir do ISO 8601).
- `exitvehicle` (`user` e `admin`): enviar `{"method":"exitvehicle","data":{"token":"...","licensePlate":"...","durationMinutes":N}}` -> exibir resumo de saída com `entryTime`, `exitTime`, `durationMinutes` e `amount` formatado em `R$`.
- `readusers` (apenas perfil `admin`): enviar `{"method":"readusers","data":{"token":"..."}}` -> popular tabela administrativa de usuários (`name`, `username`, `role`).
- `readvehicles` (apenas perfil `admin`): enviar `{"method":"readvehicles","data":{"token":"..."}}` -> popular tabela administrativa de todos os veículos (`brand`, `model`, `type`, `licensePlate`).

### 12.3. Requisições e telas existentes a atualizar no cliente
- **Tela/formulário de `updatevaga` (Admin)**:
  - Remover o campo de placa (`licensePlate`), remover a opção `"ocupada"` do combo de status (deixar apenas `"disponivel"` e `"fora_de_servico"`) e remover edição de `type`;
  - Enviar apenas os campos alterados entre `newSpotName`, `floor` e `status` (garantindo pelo menos um campo);
  - Ocultar a ação de `updatevaga` para usuários com `role=user`.
- **Tela de localização (`findvehicle`)**:
  - Passar a exibir `ticketId` e `entryTime` (formatado amigavelmente a partir do ISO 8601 `yyyy-MM-ddTHH:mm:ss`).
- **Nova tela/painel de Disponibilidade (`getavailability`)**: acessível por `user` e `admin`, listando por andar total de vagas, disponíveis, elétricas disponíveis e combustão disponíveis.
- **Fluxo de Entrada e Saída**:
  - Para `user`: botões/telas para **Registrar Entrada (`entervehicle`)** selecionando um dos seus veículos (`getvehicles`) e **Registrar Saída (`exitvehicle`)** informando a placa e `durationMinutes` inteiro `> 0`.
  - Para `admin`: ocultar `entervehicle`, `createvehicle`, `getvehicles`, `updatevehicle`; habilitar `exitvehicle` para liberar qualquer veículo estacionado, além das listagens `readusers` e `readvehicles`.
- **Tratamento de `model == null`**: garantir que todas as tabelas e formulários de veículos tratem `model` nulo sem lançar exceção.

### 12.4. Tratamento obrigatório de respostas `401` e erros globais no cliente
- **Distinção de `401`**:
  - **Encerrar sessão local e redirecionar para login SOMENTE** quando `statusCode == 401` e `message` for `"Sessão inválida ou expirada. Faça login novamente."`;
  - Quando `statusCode == 401` com mensagem de permissão insuficiente (ex.: `"Operação permitida apenas para usuários."`, `"Operação permitida somente a administradores"`, `"Operação permitida apenas para administradores."`), **preservar o token/sessão ativa** e apenas exibir o alerta ao usuário.
- **Tratar novos `409` de estacionamento** exibindo diretamente a `message` retornada pelo servidor (estacionamento lotado, sem vagas para elétricos, sem vagas para combustão, veículo já estacionado, vaga ocupada).
- **Manter o protocolo TCP**: abrir uma nova conexão TCP por requisição, enviar 1 linha JSON UTF-8, ler 1 linha JSON de resposta e fechar o socket.
