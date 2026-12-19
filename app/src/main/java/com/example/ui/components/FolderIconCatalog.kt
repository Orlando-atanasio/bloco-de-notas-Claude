package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.Architecture
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.AttachMoney
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CarRepair
import androidx.compose.material.icons.rounded.Carpenter
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Chair
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.DirectionsBoat
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Diversity3
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Elderly
import androidx.compose.material.icons.rounded.ElectricCar
import androidx.compose.material.icons.rounded.ElectricalServices
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Engineering
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.FormatPaint
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Foundation
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Hardware
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Hvac
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.LocalTaxi
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PedalBike
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PestControl
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Phishing
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Plumbing
import androidx.compose.material.icons.rounded.PointOfSale
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.PrecisionManufacturing
import androidx.compose.material.icons.rounded.PriceCheck
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.RealEstateAgent
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Roofing
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.SquareFoot
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SupervisorAccount
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Villa
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wallet
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material.icons.rounded.Yard
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AnoteColors
import com.example.utils.RichTextSpans
import androidx.compose.ui.graphics.luminance
import java.text.Normalizer
import java.util.Locale

enum class FolderIconCategory(val label: String) {
    ALL("Todos"),
    PEOPLE("Pessoas e Equipe"),
    HOME("Casa e Obra"),
    FINANCE("Finanças"),
    WORK("Trabalho"),
    COMMS("E-mail e Web"),
    TECH("Tech e IA"),
    VEHICLES("Veículos"),
    HEALTH("Saúde"),
    STUDY("Estudos"),
    LIFESTYLE("Lazer"),
    NATURE("Geral")
}

data class FolderIconTone(
    val id: String,
    val label: String,
    val lightIcon: Color,
    val lightBgTop: Color,
    val lightBgBottom: Color,
    val lightBorder: Color,
    val darkIcon: Color,
    val darkBgTop: Color,
    val darkBgBottom: Color,
    val darkBorder: Color
) {
    fun iconColor(isDark: Boolean): Color = if (isDark) darkIcon else lightIcon
    fun bgTop(isDark: Boolean): Color = if (isDark) darkBgTop else lightBgTop
    fun bgBottom(isDark: Boolean): Color = if (isDark) darkBgBottom else lightBgBottom
    fun borderColor(isDark: Boolean): Color = if (isDark) darkBorder else lightBorder
}

data class FolderIconOption(
    val id: String,
    val label: String,
    val category: FolderIconCategory,
    val defaultToneId: String,
    val icon: ImageVector,
    val keywords: String = ""
)

data class ParsedFolderIcon(
    val iconId: String?,
    val toneOverrideId: String?,
    val nameColorHex: String? = null
)

object FolderIconCatalog {
    val TONES: List<FolderIconTone> = listOf(
        FolderIconTone(
            id = "emerald",
            label = "Esmeralda",
            lightIcon = Color(0xFF0F6E4A),
            lightBgTop = Color(0xFFECFDF5),
            lightBgBottom = Color(0xFFD1FAE5),
            lightBorder = Color(0xFF9DE6C5),
            darkIcon = Color(0xFF5EE0A4),
            darkBgTop = Color(0xFF1A3A2D),
            darkBgBottom = Color(0xFF12261E),
            darkBorder = Color(0xFF356B54)
        ),
        FolderIconTone(
            id = "amber",
            label = "Âmbar",
            lightIcon = Color(0xFFB45309),
            lightBgTop = Color(0xFFFFFBEB),
            lightBgBottom = Color(0xFFFDE68A),
            lightBorder = Color(0xFFF6CF6B),
            darkIcon = Color(0xFFFBBF24),
            darkBgTop = Color(0xFF3D2E12),
            darkBgBottom = Color(0xFF281E0D),
            darkBorder = Color(0xFF6B501F)
        ),
        FolderIconTone(
            id = "terracotta",
            label = "Terracota",
            lightIcon = Color(0xFFC2410C),
            lightBgTop = Color(0xFFFFF7ED),
            lightBgBottom = Color(0xFFFED7AA),
            lightBorder = Color(0xFFFABA7B),
            darkIcon = Color(0xFFFB923C),
            darkBgTop = Color(0xFF3B2416),
            darkBgBottom = Color(0xFF261810),
            darkBorder = Color(0xFF694028)
        ),
        FolderIconTone(
            id = "slate_blue",
            label = "Azul",
            lightIcon = Color(0xFF1D4ED8),
            lightBgTop = Color(0xFFEFF6FF),
            lightBgBottom = Color(0xFFDBEAFE),
            lightBorder = Color(0xFFB4D1FA),
            darkIcon = Color(0xFF60A5FA),
            darkBgTop = Color(0xFF192B45),
            darkBgBottom = Color(0xFF121D2E),
            darkBorder = Color(0xFF314F7A)
        ),
        FolderIconTone(
            id = "indigo",
            label = "Índigo",
            lightIcon = Color(0xFF4338CA),
            lightBgTop = Color(0xFFEEF2FF),
            lightBgBottom = Color(0xFFE0E7FF),
            lightBorder = Color(0xFFC0CBF9),
            darkIcon = Color(0xFF818CF8),
            darkBgTop = Color(0xFF23264A),
            darkBgBottom = Color(0xFF181A33),
            darkBorder = Color(0xFF424782)
        ),
        FolderIconTone(
            id = "violet",
            label = "Violeta",
            lightIcon = Color(0xFF6D28D9),
            lightBgTop = Color(0xFFF5F3FF),
            lightBgBottom = Color(0xFFEDE9FE),
            lightBorder = Color(0xFFD2C4FB),
            darkIcon = Color(0xFFA78BFA),
            darkBgTop = Color(0xFF2D214A),
            darkBgBottom = Color(0xFF1E1632),
            darkBorder = Color(0xFF533D82)
        ),
        FolderIconTone(
            id = "teal",
            label = "Petróleo",
            lightIcon = Color(0xFF0F766E),
            lightBgTop = Color(0xFFF0FDFA),
            lightBgBottom = Color(0xFFCCFBF1),
            lightBorder = Color(0xFF91E5D5),
            darkIcon = Color(0xFF2DD4BF),
            darkBgTop = Color(0xFF163636),
            darkBgBottom = Color(0xFF102525),
            darkBorder = Color(0xFF296161)
        ),
        FolderIconTone(
            id = "rose",
            label = "Coral",
            lightIcon = Color(0xFFBE123C),
            lightBgTop = Color(0xFFFFF1F2),
            lightBgBottom = Color(0xFFFFE4E6),
            lightBorder = Color(0xFFFBBEC5),
            darkIcon = Color(0xFFFB7185),
            darkBgTop = Color(0xFF3E1D27),
            darkBgBottom = Color(0xFF29141A),
            darkBorder = Color(0xFF6E3546)
        ),
        FolderIconTone(
            id = "forest",
            label = "Floresta",
            lightIcon = Color(0xFF1E3A2B),
            lightBgTop = Color(0xFFF2F7F4),
            lightBgBottom = Color(0xFFDCEBE2),
            lightBorder = Color(0xFFB5D1C0),
            darkIcon = Color(0xFF6BBF8E),
            darkBgTop = Color(0xFF1C3024),
            darkBgBottom = Color(0xFF132119),
            darkBorder = Color(0xFF355944)
        ),
        FolderIconTone(
            id = "graphite",
            label = "Grafite",
            lightIcon = Color(0xFF334155),
            lightBgTop = Color(0xFFF8FAFC),
            lightBgBottom = Color(0xFFE2E8F0),
            lightBorder = Color(0xFFCBD5E1),
            darkIcon = Color(0xFFCBD5E1),
            darkBgTop = Color(0xFF2A2E37),
            darkBgBottom = Color(0xFF1E2128),
            darkBorder = Color(0xFF474E5C)
        )
    )

    private val tonesById = TONES.associateBy { it.id }

    val ICONS: List<FolderIconOption> = listOf(
        // Pessoas, Equipe & Mão de Obra
        FolderIconOption("engineering", "Técnico", FolderIconCategory.PEOPLE, "amber", Icons.Rounded.Engineering, "capacete obra engenheiro pedreiro mao de obra servicos prestados trabalhador operario mestre"),
        FolderIconOption("person", "Pessoa", FolderIconCategory.PEOPLE, "slate_blue", Icons.Rounded.Person, "individual sozinho cliente perfil titular contato usuario"),
        FolderIconOption("group", "Dupla", FolderIconCategory.PEOPLE, "indigo", Icons.Rounded.Group, "duas pessoas 2 pessoas casal socios dupla equipe"),
        FolderIconOption("groups", "Equipe", FolderIconCategory.PEOPLE, "teal", Icons.Rounded.Groups, "tres pessoas 3 pessoas time grupo funcionarios mao de obra turma"),
        FolderIconOption("diversity_3", "Time", FolderIconCategory.PEOPLE, "emerald", Icons.Rounded.Diversity3, "colaboradores 3 pessoas comunidade grupo rede parceiros"),
        FolderIconOption("supervisor_account", "Gestor", FolderIconCategory.PEOPLE, "forest", Icons.Rounded.SupervisorAccount, "encarregado chefe lider gerente duas pessoas 2 pessoas"),
        FolderIconOption("handshake", "Parceria", FolderIconCategory.PEOPLE, "emerald", Icons.Rounded.Handshake, "acordo prestacao de servico negocio contrato mao de obra"),
        FolderIconOption("support_agent", "Atendente", FolderIconCategory.PEOPLE, "slate_blue", Icons.Rounded.SupportAgent, "suporte servico cliente central atendimento prestador"),
        FolderIconOption("badge", "Crachá", FolderIconCategory.PEOPLE, "indigo", Icons.Rounded.Badge, "funcionario colaborador prestador identificacao rh"),
        FolderIconOption("manage_accounts", "Perfil", FolderIconCategory.PEOPLE, "graphite", Icons.Rounded.ManageAccounts, "gerenciar pessoa conta usuario cadastro"),
        FolderIconOption("person_search", "Recrutar", FolderIconCategory.PEOPLE, "violet", Icons.Rounded.PersonSearch, "selecao rh profissional busca candidato"),
        FolderIconOption("record_voice_over", "Consultor", FolderIconCategory.PEOPLE, "terracotta", Icons.Rounded.RecordVoiceOver, "palestra vendedor atendimento voz instrutor"),
        FolderIconOption("face", "Pessoal", FolderIconCategory.PEOPLE, "amber", Icons.Rounded.Face, "rosto eu particular diario"),
        FolderIconOption("elderly", "Cuidado+", FolderIconCategory.PEOPLE, "rose", Icons.Rounded.Elderly, "idosos pais familia cuidado"),

        // Casa, Obra e Serviços
        FolderIconOption("home", "Casa", FolderIconCategory.HOME, "terracotta", Icons.Rounded.Home, "lar imovel residencia"),
        FolderIconOption("villa", "Sobrado", FolderIconCategory.HOME, "terracotta", Icons.Rounded.Villa, "casa campo chacara residencia"),
        FolderIconOption("apartment", "Prédio", FolderIconCategory.HOME, "slate_blue", Icons.Rounded.Apartment, "apartamento condominio edificio"),
        FolderIconOption("construction", "Reforma", FolderIconCategory.HOME, "terracotta", Icons.Rounded.Construction, "obra construcao pedreiro casa mao de obra"),
        FolderIconOption("handyman", "Serviços", FolderIconCategory.HOME, "amber", Icons.Rounded.Handyman, "manutencao reparos prestados conserto mao de obra"),
        FolderIconOption("hardware", "Martelo", FolderIconCategory.HOME, "terracotta", Icons.Rounded.Hardware, "obra carpintaria mao de obra ferramenta"),
        FolderIconOption("carpenter", "Marcenaria", FolderIconCategory.HOME, "amber", Icons.Rounded.Carpenter, "madeira serra carpinteiro moveis"),
        FolderIconOption("format_paint", "Pintura", FolderIconCategory.HOME, "violet", Icons.Rounded.FormatPaint, "pintor tinta parede acabamento"),
        FolderIconOption("roofing", "Telhado", FolderIconCategory.HOME, "terracotta", Icons.Rounded.Roofing, "cobertura calha obra casa"),
        FolderIconOption("foundation", "Estrutura", FolderIconCategory.HOME, "graphite", Icons.Rounded.Foundation, "alvenaria laje concreto fundacao"),
        FolderIconOption("architecture", "Projeto", FolderIconCategory.HOME, "indigo", Icons.Rounded.Architecture, "arquitetura planta engenharia"),
        FolderIconOption("square_foot", "Medidas", FolderIconCategory.HOME, "teal", Icons.Rounded.SquareFoot, "area metragem planta reforma"),
        FolderIconOption("build", "Ferramentas", FolderIconCategory.HOME, "graphite", Icons.Rounded.Build, "chave oficina equipamento"),
        FolderIconOption("plumbing", "Hidráulica", FolderIconCategory.HOME, "teal", Icons.Rounded.Plumbing, "agua encanamento cano banheiro encanador"),
        FolderIconOption("electrical_services", "Elétrica", FolderIconCategory.HOME, "amber", Icons.Rounded.ElectricalServices, "energia fio tomada eletricista"),
        FolderIconOption("hvac", "Clima/AC", FolderIconCategory.HOME, "slate_blue", Icons.Rounded.Hvac, "ar condicionado refrigeracao ventilacao"),
        FolderIconOption("chair", "Móveis", FolderIconCategory.HOME, "terracotta", Icons.Rounded.Chair, "decoracao sofa sala casa"),
        FolderIconOption("kitchen", "Cozinha", FolderIconCategory.HOME, "terracotta", Icons.Rounded.Kitchen, "geladeira fogao eletro"),
        FolderIconOption("cleaning_services", "Limpeza", FolderIconCategory.HOME, "teal", Icons.Rounded.CleaningServices, "faxina organizacao diarista"),
        FolderIconOption("local_laundry_service", "Lavanderia", FolderIconCategory.HOME, "slate_blue", Icons.Rounded.LocalLaundryService, "roupas lavar maquina"),
        FolderIconOption("yard", "Jardineiro", FolderIconCategory.HOME, "emerald", Icons.Rounded.Yard, "jardim grama poda paisagismo"),
        FolderIconOption("pest_control", "Pragas", FolderIconCategory.HOME, "rose", Icons.Rounded.PestControl, "dedetizacao controle pragas"),
        FolderIconOption("local_shipping", "Frete", FolderIconCategory.HOME, "amber", Icons.Rounded.LocalShipping, "mudanca caminhao entrega carreto transporte"),
        FolderIconOption("warehouse", "Depósito", FolderIconCategory.HOME, "graphite", Icons.Rounded.Warehouse, "galpao estoque armazenamento"),
        FolderIconOption("vpn_key", "Login", FolderIconCategory.HOME, "amber", Icons.Rounded.VpnKey, "senha acesso app conta chave"),
        FolderIconOption("key", "Chaves", FolderIconCategory.HOME, "amber", Icons.Rounded.Key, "acesso segredo cofre senha"),
        FolderIconOption("security", "Segurança", FolderIconCategory.HOME, "forest", Icons.Rounded.Security, "protecao seguro garantia alarme"),
        FolderIconOption("lock", "Privado", FolderIconCategory.HOME, "graphite", Icons.Rounded.Lock, "cofre restrito sigiloso senha"),

        // Finanças
        FolderIconOption("trending_up", "Investir", FolderIconCategory.FINANCE, "emerald", Icons.Rounded.TrendingUp, "investimentos acoes renda fii bolsa"),
        FolderIconOption("show_chart", "Bolsa", FolderIconCategory.FINANCE, "emerald", Icons.Rounded.ShowChart, "grafico mercado trading corretora"),
        FolderIconOption("bar_chart", "Balanço", FolderIconCategory.FINANCE, "teal", Icons.Rounded.BarChart, "resultado receita despesa comparativo"),
        FolderIconOption("account_balance", "Banco", FolderIconCategory.FINANCE, "emerald", Icons.Rounded.AccountBalance, "corretora conta poupanca pix financeiro"),
        FolderIconOption("account_balance_wallet", "Conta", FolderIconCategory.FINANCE, "forest", Icons.Rounded.AccountBalanceWallet, "saldo carteira banco"),
        FolderIconOption("currency_exchange", "Câmbio", FolderIconCategory.FINANCE, "teal", Icons.Rounded.CurrencyExchange, "dolar euro conversao moedas"),
        FolderIconOption("savings", "Reserva", FolderIconCategory.FINANCE, "emerald", Icons.Rounded.Savings, "economia cofrinho meta guardar dinheiro"),
        FolderIconOption("receipt_long", "Orçamento", FolderIconCategory.FINANCE, "amber", Icons.Rounded.ReceiptLong, "nota fiscal recibo conta despesa"),
        FolderIconOption("request_quote", "Cotação", FolderIconCategory.FINANCE, "amber", Icons.Rounded.RequestQuote, "proposta orcamento valor preco"),
        FolderIconOption("point_of_sale", "Caixa", FolderIconCategory.FINANCE, "emerald", Icons.Rounded.PointOfSale, "pdv venda maquininha faturamento"),
        FolderIconOption("calculate", "Cálculos", FolderIconCategory.FINANCE, "slate_blue", Icons.Rounded.Calculate, "planilha custo juros matematica"),
        FolderIconOption("payments", "Pagamentos", FolderIconCategory.FINANCE, "emerald", Icons.Rounded.Payments, "salario boleto transferencia pix"),
        FolderIconOption("credit_card", "Cartões", FolderIconCategory.FINANCE, "indigo", Icons.Rounded.CreditCard, "credito debito fatura banco"),
        FolderIconOption("wallet", "Carteira", FolderIconCategory.FINANCE, "forest", Icons.Rounded.Wallet, "financas saldo mes"),
        FolderIconOption("price_check", "Preços", FolderIconCategory.FINANCE, "emerald", Icons.Rounded.PriceCheck, "tabela praticados cotacao valores"),
        FolderIconOption("attach_money", "Dinheiro", FolderIconCategory.FINANCE, "emerald", Icons.Rounded.AttachMoney, "dolar real lucro caixa"),
        FolderIconOption("pie_chart", "Carteira %", FolderIconCategory.FINANCE, "teal", Icons.Rounded.PieChart, "relatorio grafico alocacao patrimonio"),

        // Trabalho e Jurídico
        FolderIconOption("business", "Empresas", FolderIconCategory.WORK, "slate_blue", Icons.Rounded.Business, "cnpj escritorio fornecedor corporativo"),
        FolderIconOption("work", "Trabalho", FolderIconCategory.WORK, "indigo", Icons.Rounded.Work, "emprego projeto carreira agenda"),
        FolderIconOption("precision_manufacturing", "Indústria", FolderIconCategory.WORK, "graphite", Icons.Rounded.PrecisionManufacturing, "fabrica maquina producao"),
        FolderIconOption("agriculture", "Agro", FolderIconCategory.WORK, "forest", Icons.Rounded.Agriculture, "sitio fazenda trator campo"),
        FolderIconOption("gavel", "Jurídico", FolderIconCategory.WORK, "terracotta", Icons.Rounded.Gavel, "licitacoes processo lei advogado juiz"),
        FolderIconOption("balance", "Justiça", FolderIconCategory.WORK, "indigo", Icons.Rounded.Balance, "balanca direito lei processo"),
        FolderIconOption("policy", "Seguro", FolderIconCategory.WORK, "teal", Icons.Rounded.Policy, "apolice garantia norma protecao"),
        FolderIconOption("real_estate_agent", "Imóveis", FolderIconCategory.WORK, "forest", Icons.Rounded.RealEstateAgent, "usucapiao escritura terreno aluguel"),
        FolderIconOption("verified", "Normas", FolderIconCategory.WORK, "teal", Icons.Rounded.Verified, "padroes certificacao qualidade regra"),
        FolderIconOption("assignment", "Contratos", FolderIconCategory.WORK, "slate_blue", Icons.Rounded.Assignment, "documento clausula acordo tarefa"),
        FolderIconOption("checklist", "Listas", FolderIconCategory.WORK, "emerald", Icons.Rounded.Checklist, "tarefas pendencias conferido"),
        FolderIconOption("fact_check", "Checklist", FolderIconCategory.WORK, "emerald", Icons.Rounded.FactCheck, "auditoria revisao conferencia"),
        FolderIconOption("assessment", "Relatório", FolderIconCategory.WORK, "indigo", Icons.Rounded.Assessment, "analise indicador resultado"),
        FolderIconOption("description", "Docs", FolderIconCategory.WORK, "graphite", Icons.Rounded.Description, "arquivo pdf texto certidao"),
        FolderIconOption("folder_copy", "Arquivos", FolderIconCategory.WORK, "slate_blue", Icons.Rounded.FolderCopy, "pastas copias documentos"),
        FolderIconOption("schedule", "Prazos", FolderIconCategory.WORK, "amber", Icons.Rounded.Schedule, "horario tempo agenda cronograma"),
        FolderIconOption("warning", "Alertas", FolderIconCategory.WORK, "rose", Icons.Rounded.Warning, "desqualificadas cuidado lista negra atencao"),
        FolderIconOption("lightbulb", "Dicas", FolderIconCategory.WORK, "amber", Icons.Rounded.Lightbulb, "macetes ideias inspiracao truque"),

        // E-mail e Web
        FolderIconOption("email", "E-mails", FolderIconCategory.COMMS, "indigo", Icons.Rounded.Email, "correio gmail caixa mensagem contato"),
        FolderIconOption("public", "Sites", FolderIconCategory.COMMS, "slate_blue", Icons.Rounded.Public, "web internet portal navegador endereco"),
        FolderIconOption("wifi", "Internet", FolderIconCategory.COMMS, "teal", Icons.Rounded.Wifi, "telefonia fibra roteador plano"),
        FolderIconOption("router", "Roteador", FolderIconCategory.COMMS, "graphite", Icons.Rounded.Router, "modem rede cabo wifi"),
        FolderIconOption("phone_android", "Telefonia", FolderIconCategory.COMMS, "slate_blue", Icons.Rounded.PhoneAndroid, "celular operadora chip ligacao"),
        FolderIconOption("chat", "Mensagens", FolderIconCategory.COMMS, "emerald", Icons.Rounded.Chat, "conversa whatsapp atendimento"),
        FolderIconOption("forum", "Suporte", FolderIconCategory.COMMS, "indigo", Icons.Rounded.Forum, "protocolo chamado debate"),
        FolderIconOption("headset_mic", "Reunião", FolderIconCategory.COMMS, "violet", Icons.Rounded.HeadsetMic, "call headset ligacao atendimento"),
        FolderIconOption("videocam", "Vídeos", FolderIconCategory.COMMS, "rose", Icons.Rounded.Videocam, "gravacao chamada filmagem"),
        FolderIconOption("contacts", "Contatos", FolderIconCategory.COMMS, "terracotta", Icons.Rounded.Contacts, "agenda telefone pessoa cliente"),
        FolderIconOption("cloud", "Nuvem", FolderIconCategory.COMMS, "slate_blue", Icons.Rounded.Cloud, "backup drive storage sincronizar"),
        FolderIconOption("link", "Links", FolderIconCategory.COMMS, "teal", Icons.Rounded.Link, "url favorito atalho site"),
        FolderIconOption("language", "Idiomas", FolderIconCategory.COMMS, "violet", Icons.Rounded.Language, "global traduzir ingles"),

        // Tech e IA
        FolderIconOption("auto_awesome", "Prompts", FolderIconCategory.TECH, "violet", Icons.Rounded.AutoAwesome, "ia inteligencia artificial chatgpt gemini"),
        FolderIconOption("smart_toy", "Assistente", FolderIconCategory.TECH, "violet", Icons.Rounded.SmartToy, "bot automacao robo ia"),
        FolderIconOption("psychology", "Ideias IA", FolderIconCategory.TECH, "violet", Icons.Rounded.Psychology, "mente estudo estrategia prompt"),
        FolderIconOption("code", "App / Dev", FolderIconCategory.TECH, "indigo", Icons.Rounded.Code, "criacao programacao codigo software"),
        FolderIconOption("terminal", "Scripts", FolderIconCategory.TECH, "graphite", Icons.Rounded.Terminal, "comando linux sistema dev"),
        FolderIconOption("smartphone", "Celulares", FolderIconCategory.TECH, "slate_blue", Icons.Rounded.Smartphone, "comparativo smartphone android iphone"),
        FolderIconOption("computer", "PC / Note", FolderIconCategory.TECH, "graphite", Icons.Rounded.Computer, "notebook desktop computador"),
        FolderIconOption("devices", "Eletrônicos", FolderIconCategory.TECH, "teal", Icons.Rounded.Devices, "gadget tablet tv tecnologia"),
        FolderIconOption("memory", "Hardware", FolderIconCategory.TECH, "indigo", Icons.Rounded.Memory, "processador memoria peca"),
        FolderIconOption("qr_code_2", "QR / Pix", FolderIconCategory.TECH, "emerald", Icons.Rounded.QrCode2, "codigo pix scanner"),
        FolderIconOption("password", "Senhas", FolderIconCategory.TECH, "amber", Icons.Rounded.Password, "pin codigo acesso login"),
        FolderIconOption("fingerprint", "Biometria", FolderIconCategory.TECH, "teal", Icons.Rounded.Fingerprint, "digital seguranca acesso"),
        FolderIconOption("tune", "Ajustes", FolderIconCategory.TECH, "graphite", Icons.Rounded.Tune, "configuracao parametro controle"),

        // Veículos e Viagem
        FolderIconOption("directions_car", "Carros", FolderIconCategory.VEHICLES, "slate_blue", Icons.Rounded.DirectionsCar, "automoveis veiculo revisao seguro carro"),
        FolderIconOption("electric_car", "Elétrico", FolderIconCategory.VEHICLES, "emerald", Icons.Rounded.ElectricCar, "carro eletrico hibrido recarga"),
        FolderIconOption("car_repair", "Oficina", FolderIconCategory.VEHICLES, "terracotta", Icons.Rounded.CarRepair, "mecanica troca oleo pneu revisao"),
        FolderIconOption("two_wheeler", "Moto", FolderIconCategory.VEHICLES, "amber", Icons.Rounded.TwoWheeler, "motocicleta bike"),
        FolderIconOption("pedal_bike", "Bike", FolderIconCategory.VEHICLES, "teal", Icons.Rounded.PedalBike, "bicicleta ciclismo pedal"),
        FolderIconOption("local_taxi", "Táxi/App", FolderIconCategory.VEHICLES, "amber", Icons.Rounded.LocalTaxi, "uber transporte corrida"),
        FolderIconOption("local_gas_station", "Combustível", FolderIconCategory.VEHICLES, "rose", Icons.Rounded.LocalGasStation, "gasolina etanol posto consumo"),
        FolderIconOption("flight", "Viagens", FolderIconCategory.VEHICLES, "teal", Icons.Rounded.Flight, "aviao ferias passagem"),
        FolderIconOption("hotel", "Hotel", FolderIconCategory.VEHICLES, "indigo", Icons.Rounded.Hotel, "hospedagem pousada viagem"),
        FolderIconOption("luggage", "Mala", FolderIconCategory.VEHICLES, "amber", Icons.Rounded.Luggage, "roteiro passeio turismo"),
        FolderIconOption("map", "Mapas", FolderIconCategory.VEHICLES, "emerald", Icons.Rounded.Map, "rota estrada direcao endereco"),
        FolderIconOption("location_on", "Locais", FolderIconCategory.VEHICLES, "rose", Icons.Rounded.LocationOn, "lugar ponto endereco mapa"),
        FolderIconOption("directions_boat", "Náutica", FolderIconCategory.VEHICLES, "slate_blue", Icons.Rounded.DirectionsBoat, "barco lancha mar pesca"),

        // Saúde e Família
        FolderIconOption("medical_services", "Médicos", FolderIconCategory.HEALTH, "rose", Icons.Rounded.MedicalServices, "saude consulta exame clinica"),
        FolderIconOption("medication", "Remédios", FolderIconCategory.HEALTH, "rose", Icons.Rounded.Medication, "farmacia receita comprimido"),
        FolderIconOption("vaccines", "Vacinas", FolderIconCategory.HEALTH, "teal", Icons.Rounded.Vaccines, "injecao imunizacao posto"),
        FolderIconOption("monitor_heart", "Cardio", FolderIconCategory.HEALTH, "rose", Icons.Rounded.MonitorHeart, "exame pressao coracao"),
        FolderIconOption("local_hospital", "Hospital", FolderIconCategory.HEALTH, "rose", Icons.Rounded.LocalHospital, "emergencia plano saude dentista"),
        FolderIconOption("favorite", "Cuidados", FolderIconCategory.HEALTH, "rose", Icons.Rounded.Favorite, "coracao bem estar amor pessoal"),
        FolderIconOption("child_care", "Filhos", FolderIconCategory.HEALTH, "amber", Icons.Rounded.ChildCare, "crianca escola bebe familia"),
        FolderIconOption("family_restroom", "Família", FolderIconCategory.HEALTH, "terracotta", Icons.Rounded.FamilyRestroom, "parentes casa aniversario"),
        FolderIconOption("fitness_center", "Academia", FolderIconCategory.HEALTH, "emerald", Icons.Rounded.FitnessCenter, "treino exercicio musculacao"),
        FolderIconOption("directions_run", "Corrida", FolderIconCategory.HEALTH, "amber", Icons.Rounded.DirectionsRun, "caminhada esporte saude"),
        FolderIconOption("spa", "Bem-estar", FolderIconCategory.HEALTH, "teal", Icons.Rounded.Spa, "relaxamento descanso cuidado"),
        FolderIconOption("self_improvement", "Hábitos", FolderIconCategory.HEALTH, "violet", Icons.Rounded.SelfImprovement, "rotina meditacao foco"),

        // Estudos e Leitura
        FolderIconOption("school", "Estudos", FolderIconCategory.STUDY, "indigo", Icons.Rounded.School, "geral curso faculdade prova aula"),
        FolderIconOption("menu_book", "Livros", FolderIconCategory.STUDY, "terracotta", Icons.Rounded.MenuBook, "leitura biblioteca resumo"),
        FolderIconOption("auto_stories", "Anotações", FolderIconCategory.STUDY, "amber", Icons.Rounded.AutoStories, "caderno diario capitulo"),
        FolderIconOption("edit_note", "Rascunhos", FolderIconCategory.STUDY, "forest", Icons.Rounded.EditNote, "texto escrever lista"),
        FolderIconOption("science", "Pesquisa", FolderIconCategory.STUDY, "teal", Icons.Rounded.Science, "ciencia laboratorio experimento"),
        FolderIconOption("history_edu", "Redação", FolderIconCategory.STUDY, "graphite", Icons.Rounded.HistoryEdu, "artigo escrita historia"),
        FolderIconOption("translate", "Tradução", FolderIconCategory.STUDY, "indigo", Icons.Rounded.Translate, "dicionario idioma ingles"),

        // Compras e Lazer
        FolderIconOption("shopping_cart", "Mercado", FolderIconCategory.LIFESTYLE, "emerald", Icons.Rounded.ShoppingCart, "supermercados compras lista alimentos"),
        FolderIconOption("shopping_bag", "Compras", FolderIconCategory.LIFESTYLE, "terracotta", Icons.Rounded.ShoppingBag, "loja pedidos entregas"),
        FolderIconOption("storefront", "Comércio", FolderIconCategory.LIFESTYLE, "amber", Icons.Rounded.Storefront, "fornecedor feira mercado"),
        FolderIconOption("restaurant", "Receitas", FolderIconCategory.LIFESTYLE, "terracotta", Icons.Rounded.Restaurant, "comida restaurante jantar cozinha"),
        FolderIconOption("local_cafe", "Café", FolderIconCategory.LIFESTYLE, "amber", Icons.Rounded.LocalCafe, "cafeteria padaria encontro"),
        FolderIconOption("movie", "Filmes", FolderIconCategory.LIFESTYLE, "violet", Icons.Rounded.Movie, "series cinema streaming netflix"),
        FolderIconOption("music_note", "Música", FolderIconCategory.LIFESTYLE, "rose", Icons.Rounded.MusicNote, "audio playlist som show"),
        FolderIconOption("sports_esports", "Jogos", FolderIconCategory.LIFESTYLE, "indigo", Icons.Rounded.SportsEsports, "game console hobby"),
        FolderIconOption("sports_soccer", "Esportes", FolderIconCategory.LIFESTYLE, "emerald", Icons.Rounded.SportsSoccer, "futebol time campeonato"),
        FolderIconOption("camera_alt", "Fotos", FolderIconCategory.LIFESTYLE, "slate_blue", Icons.Rounded.CameraAlt, "imagem video galeria camera"),
        FolderIconOption("celebration", "Eventos", FolderIconCategory.LIFESTYLE, "amber", Icons.Rounded.Celebration, "festa comemoracao aniversario"),
        FolderIconOption("palette", "Arte", FolderIconCategory.LIFESTYLE, "violet", Icons.Rounded.Palette, "design cores criativo pintura"),

        // Natureza e Geral
        FolderIconOption("phishing", "Peixes", FolderIconCategory.NATURE, "teal", Icons.Rounded.Phishing, "nomes pesca aquario anzol"),
        FolderIconOption("pets", "Pets", FolderIconCategory.NATURE, "terracotta", Icons.Rounded.Pets, "cachorro gato veterinario animal"),
        FolderIconOption("eco", "Natureza", FolderIconCategory.NATURE, "emerald", Icons.Rounded.Eco, "planta sustentabilidade verde"),
        FolderIconOption("park", "Jardim", FolderIconCategory.NATURE, "forest", Icons.Rounded.Park, "arvore quintal flor horta"),
        FolderIconOption("water_drop", "Água", FolderIconCategory.NATURE, "slate_blue", Icons.Rounded.WaterDrop, "chuva piscina tanque"),
        FolderIconOption("wb_sunny", "Rotina", FolderIconCategory.NATURE, "amber", Icons.Rounded.WbSunny, "dia sol planejamento"),
        FolderIconOption("star", "Favoritos", FolderIconCategory.NATURE, "amber", Icons.Rounded.Star, "destaque importante especial"),
        FolderIconOption("bookmark", "Marcadores", FolderIconCategory.NATURE, "indigo", Icons.Rounded.Bookmark, "salvo referencia ler depois"),
        FolderIconOption("label", "Etiquetas", FolderIconCategory.NATURE, "violet", Icons.Rounded.Label, "tag categoria tema"),
        FolderIconOption("event", "Agenda", FolderIconCategory.NATURE, "rose", Icons.Rounded.Event, "data prazo compromisso calendario"),
        FolderIconOption("inventory_2", "Arquivo", FolderIconCategory.NATURE, "graphite", Icons.Rounded.Inventory2, "caixa guardado historico antigo"),
        FolderIconOption("folder_special", "Especial", FolderIconCategory.NATURE, "amber", Icons.Rounded.FolderSpecial, "destaque pasta principal")
    )

    private val iconsById = ICONS.associateBy { it.id }

    private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")

    // Calibrated Light/Dark text color pairs matching TEXT_COLOR_OPTIONS for crisp readability
    private val ADAPTIVE_NAME_COLORS: Map<String, Pair<Color, Color>> = mapOf(
        "#000000" to (Color(0xFF1C1C1E) to Color(0xFFF2F2F7)), // Preto -> claro no escuro
        "#8E8E93" to (Color(0xFF52525B) to Color(0xFFC7C7CC)), // Cinza
        "#2563EB" to (Color(0xFF1D4ED8) to Color(0xFF60A5FA)), // Azul
        "#DC2626" to (Color(0xFFB91C1C) to Color(0xFFF87171)), // Vermelho
        "#16A34A" to (Color(0xFF15803D) to Color(0xFF4ADE80)), // Verde
        "#D97706" to (Color(0xFFB45309) to Color(0xFFFBBF24)), // Laranja
        "#7C3AED" to (Color(0xFF6D28D9) to Color(0xFFA78BFA)), // Roxo
        "#EAB308" to (Color(0xFFA16207) to Color(0xFFFACC15))  // Amarelo (mais contraste no claro)
    )

    fun normalizeNameColorHex(raw: String?): String? {
        val trimmed = raw?.trim()?.uppercase(Locale.ROOT) ?: return null
        return trimmed.takeIf { HEX_COLOR_REGEX.matches(it) }
    }

    fun encode(iconId: String?, toneOverrideId: String?, nameColorHex: String? = null): String? {
        val cleanIcon = iconId?.trim()?.takeIf { it.isNotEmpty() && iconsById.containsKey(it) }
        val cleanTone = if (cleanIcon != null) {
            toneOverrideId?.trim()?.takeIf { it.isNotEmpty() && tonesById.containsKey(it) }
        } else {
            null
        }
        val cleanColor = normalizeNameColorHex(nameColorHex)
        if (cleanIcon == null && cleanColor == null) return null
        return when {
            cleanColor != null -> "${cleanIcon.orEmpty()}|${cleanTone.orEmpty()}|$cleanColor"
            cleanTone != null -> "$cleanIcon|$cleanTone"
            else -> cleanIcon
        }
    }

    fun parse(raw: String?): ParsedFolderIcon? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split("|", limit = 3)
        val iconId = parts.getOrNull(0)?.trim()?.takeIf { it.isNotEmpty() && iconsById.containsKey(it) }
        val toneId = if (iconId != null) {
            parts.getOrNull(1)?.trim()?.takeIf { tonesById.containsKey(it) }
        } else {
            null
        }
        val nameColorHex = normalizeNameColorHex(parts.getOrNull(2))
        if (iconId == null && nameColorHex == null) return null
        return ParsedFolderIcon(
            iconId = iconId,
            toneOverrideId = toneId,
            nameColorHex = nameColorHex
        )
    }

    fun resolveNameColor(iconSpec: String?, isDark: Boolean, fallback: Color): Color {
        val hex = parse(iconSpec)?.nameColorHex ?: return fallback
        return resolveAdaptiveTextColor(hex, isDark, fallback)
    }

    fun resolveAdaptiveTextColor(rawHex: String?, isDark: Boolean, fallback: Color): Color {
        val hex = normalizeNameColorHex(rawHex) ?: return fallback
        ADAPTIVE_NAME_COLORS[hex]?.let { (lightColor, darkColor) ->
            return if (isDark) darkColor else lightColor
        }
        val parsed = RichTextSpans.parseHexColor(hex) ?: return fallback
        val lum = parsed.luminance()
        return when {
            isDark && lum < 0.22f -> Color(0xFFF2F2F7)
            !isDark && lum > 0.68f -> Color(0xFF52525B)
            else -> parsed
        }
    }

    fun resolveOption(raw: String?): FolderIconOption? =
        parse(raw)?.iconId?.let { iconsById[it] }

    fun resolveTone(option: FolderIconOption, toneOverrideId: String?): FolderIconTone {
        return toneOverrideId?.let { tonesById[it] }
            ?: tonesById[option.defaultToneId]
            ?: TONES.first()
    }

    fun findTone(id: String?): FolderIconTone? = id?.let { tonesById[it] }

    fun search(query: String, category: FolderIconCategory): List<FolderIconOption> {
        val base = if (category == FolderIconCategory.ALL) ICONS else ICONS.filter { it.category == category }
        val norm = normalizeText(query)
        if (norm.isEmpty()) return base
        val tokens = norm.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return base.filter { option ->
            val haystack = normalizeText("${option.label} ${option.category.label} ${option.keywords} ${option.id}")
            tokens.all { haystack.contains(it) }
        }
    }

    fun suggestForName(name: String): FolderIconOption? {
        val norm = normalizeText(name)
        if (norm.length < 2) return null
        val nameTokens = norm.split(Regex("[^\\p{Alnum}]+")).filter { it.length >= 2 }
        if (nameTokens.isEmpty()) return null

        var best: FolderIconOption? = null
        var bestScore = 0
        for (option in ICONS) {
            val labelNorm = normalizeText(option.label)
            val keywordsNorm = normalizeText(option.keywords)
            var score = 0
            for (token in nameTokens) {
                when {
                    labelNorm == token -> score += 10
                    labelNorm.startsWith(token) -> score += 6
                    labelNorm.contains(token) -> score += 4
                    keywordsNorm.split(" ").any { it == token } -> score += 5
                    keywordsNorm.contains(token) -> score += 2
                }
            }
            if (score > bestScore) {
                bestScore = score
                best = option
            }
        }
        return best.takeIf { bestScore >= 4 }
    }

    private fun normalizeText(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return Regex("\\p{InCombiningDiacriticalMarks}+")
            .replace(decomposed, "")
            .lowercase(Locale.ROOT)
            .trim()
    }
}

/**
 * Renders either the classic outlined/filled [AppleFolderIcon] when [iconSpec] is null/system,
 * or a premium adaptive rounded squircle badge calibrated for Light and Dark modes.
 */
@Composable
fun FolderIconBadge(
    iconSpec: String?,
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
    filled: Boolean = false,
    defaultColor: Color = AnoteColors.BrandGreen
) {
    val parsed = if (filled) null else FolderIconCatalog.parse(iconSpec)
    val option = parsed?.iconId?.let { FolderIconCatalog.resolveOption(it) }

    if (filled || option == null) {
        Box(
            modifier = modifier.size(size),
            contentAlignment = Alignment.Center
        ) {
            AppleFolderIcon(
                modifier = Modifier.size(size * 0.80f),
                color = defaultColor,
                filled = filled
            )
        }
        return
    }

    val isDark = AnoteColors.isDark
    val tone = FolderIconCatalog.resolveTone(option, parsed.toneOverrideId)
    val cornerRadius = size * 0.27f
    val shape = RoundedCornerShape(cornerRadius)
    val bgTop = tone.bgTop(isDark)
    val bgBottom = tone.bgBottom(isDark)
    val borderColor = tone.borderColor(isDark)
    val iconColor = tone.iconColor(isDark)
    val borderWidth = if (size >= 36.dp) 1.dp else 0.75.dp
    val shadowElevation = if (!isDark && size >= 30.dp) 1.5.dp else 0.dp
    val highlightAlpha = if (isDark) 0.14f else 0.55f

    Box(
        modifier = modifier
            .size(size)
            .then(if (shadowElevation > 0.dp) Modifier.shadow(shadowElevation, shape, clip = false) else Modifier)
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(bgTop, bgBottom)
                )
            )
            .drawBehind {
                // Subtle top inner sheen for modern tactile depth
                drawLine(
                    color = Color.White.copy(alpha = highlightAlpha),
                    start = Offset(this.size.width * 0.18f, borderWidth.toPx() + 0.5f),
                    end = Offset(this.size.width * 0.82f, borderWidth.toPx() + 0.5f),
                    strokeWidth = (if (size >= 36.dp) 1.2.dp else 0.8.dp).toPx()
                )
            }
            .border(borderWidth, borderColor, shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = option.icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(size * 0.68f)
        )
    }
}
