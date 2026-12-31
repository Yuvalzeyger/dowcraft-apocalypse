-- What UA's tactics files expect to find around them. J is the game.
_G = _G or getfenv(0)
local plain = setmetatable
local each = pairs
pairs = function(t, ...) if type(t) == "function" then return t end return each(t, ...) end
super = function() end

function class(name)
	local c = {}
	c.__index = c
	c.__name = name
	plain(c, { __call = function(self, ...)
		local o = plain({}, c)
		if c.__init ~= nil then __build(c, o, ...) end
		return o
	end })
	_G[name] = c
	return function(base)
		if base == nil then return end
		plain(c, { __index = base, __call = getmetatable(c).__call })
		c.__base = base
	end
end

function __build(c, o, ...)
	local was = super
	local base = c.__base
	super = function(...) if base ~= nil and base.__init ~= nil then __build(base, o, ...) end end
	-- a class without its own __init uses the one above it
	local owner = c
	while owner ~= nil and rawget(owner, "__init") == nil do owner = owner.__base end
	if owner ~= nil then
		base = owner.__base
		owner.__init(o, ...)
	end
	super = was
end

local V = {}
V.__index = V
V.__add = function(a, b) return Vector3f(a.x + b.x, a.y + b.y, a.z + b.z) end
V.__sub = function(a, b) return Vector3f(a.x - b.x, a.y - b.y, a.z - b.z) end
V.__mul = function(a, b) if type(a) == "number" then a, b = b, a end return Vector3f(a.x * b, a.y * b, a.z * b) end
V.__eq = function(a, b) return a.x == b.x and a.z == b.z end
-- the engine's own helper: a random step of at most n to either side
function deviate_pos(n) n = n or 0 return (math.random() * 2 - 1) * n end
function Vector3f(x, y, z)
	if type(x) == "table" then return plain({ x = x.x, y = x.y, z = x.z }, V) end
	return plain({ x = x or 0, y = y or 0, z = z or 0 }, V)
end

function import(path)
	local p = string.lower(string.gsub(path, "\\", "/"))
	if __loaded[p] then return end
	__loaded[p] = true
	if string.find(p, "/plans/") or string.find(p, "/strategies/") or string.find(p, "strategyinfo") or string.find(p, "mapdb") or string.find(p, "cpu_manager") or string.find(p, "/info/") or string.find(p, "logging") or string.find(p, "unitstatshelper") then return end
	J.load(p)
end
__loaded = {}

debugprint = function() end
debugentry = debugprint
debug_raw = debugprint
debugprint_verbose = debugprint
profile_start = debugprint
profile_end = debugprint
aitrace = debugprint
ailog = debugprint
aitimelog = debugprint
dlg = debugprint
blg = debugprint
clg = debugprint
dcircle = debugprint

local function iter(l) local i = 0 return function() i = i + 1 return l[i] end end

SquadAI = { STANCE_Hold = 0, STANCE_StandGround = 1, STANCE_CeaseFire = 2, STANCE_Attack = 3, STANCE_Burn = 4, MSTANCE_Assault = 0, MSTANCE_Ranged = 1, MSTANCE_Melee = 0 }
CpuPlayer = { CT_Tactics = 1, CT_Strategy = 2, CT_Economy = 3 }
UnitStatsAI = { UC_LightInfantryLow = 0, UC_LightInfantryMed = 1, UC_LightInfantryHigh = 2, UC_HeavyInfantryMed = 3, UC_HeavyInfantryHigh = 4, UC_VehicleLow = 5, UC_VehicleMed = 6, UC_VehicleHigh = 7, UC_MonsterMed = 8, UC_MonsterHigh = 9, UC_Commander = 10, UC_BuildingLow = 11, UC_BuildingMed = 12, UC_BuildingHigh = 13, UC_AirLow = 14, UC_AirMed = 15, UC_AirHigh = 16, UC_Count = 17, UC_DemonMed = 8, UC_DemonHigh = 9 }
ResourceAmount = { RT_Requisition = 0, RT_Power = 1, RT_Pop = 2, RT_Faith = 3, RT_Souls = 4 }
ResourceAI = { RT_Requisition = 0, RT_Power = 1, RT_Pop = 2, RT_Faith = 3, RT_Souls = 4 }
PlayerStatsAI = {}
g_iGMT = 0
CpuManager = { AISettings = { iDancing = 2, iAttackDelay = 0, iTechSpeed = 0, iHandicap = 0, bAlternativeStrategies = true, bHarassing = false, bMultiBuildings = true, bRelicUnits = true, bTurrets = true, bMines = true, bUseMapDB = false, bHighSpeedAI = false, bFortressMode = false, bMassiveBattlesMode = false, bAdaptiveFiles = false }, Events = {}, ForceTech = {}, RoadMap = {} }
DefendChokePointPlan = { HarassingTime = 0 }
BuildBaseStrategy = { CanTacticSpendMoney = function() return true end }

local function none() return nil end
local function no() return false end
local function zero() return 0 end
-- anything UA asks that has no meaning here answers with nothing
local quiet = { __index = function(t, k) if type(k) == "string" and string.find(k, "^%u") then return none end return nil end }

local function first(l, test) for i = 1, #l do if test(l[i]) then return l[i] end end return nil end
local function around(l, pos, range, test)
	if type(range) ~= "number" then range = 40 end
	if pos == nil then return nil end
	local best, d = nil, range * range
	for i = 1, #l do
		local s = l[i]
		if s:IsValid() then
			local x = distance_sqr(pos, s:GetPosition())
			if x <= d and test(s) then best, d = s, x end
		end
	end
	return best
end

local foe_player = plain({ GetSquads = function() return iter(J.foes()) end, GetBases = function() return iter({}) end, IsPlayerDead = no, GetID = function() return 2 end, GetPlayerRaceName = function() return J.foerace() end, GetClass = zero, GetStartingPosition = function() return J.foehome() end, GetStrategicPointCount = zero }, quiet)
local my_player = plain({ GetSquads = function() return iter(J.mine()) end, GetBases = function() return iter({}) end, IsPlayerDead = no, GetID = function() return 1 end, GetPlayerRaceName = function() return J.race() end, IsEnemy = function(_, o) return o == foe_player end, GetStartingPosition = function() return J.home() end, GetNumBasesByBPID = function(_, id) return J.buildings(id) end, GetTotalArmyPop = zero, GetTotalSquadCount = function() return #J.mine() end }, quiet)

local function count(s, n) return s:GetNumTroopers() >= (n or 1) end
local cpu = plain({
	FindFirstEnemy = function(_, p, r, n) return around(J.foes(), p, r, function(s) return count(s, n) and not s:IsInfiltrating() end) end,
	FindFirstInfantryEnemy = function(_, p, r, n) return around(J.foes(), p, r, function(s) return count(s, n) and not s:IsVehicle() and not s:IsInfiltrating() end) end,
	FindFirstVehicleEnemy = function(_, p, r, n) return around(J.foes(), p, r, function(s) return count(s, n) and s:IsVehicle() end) end,
	FindFirstCommanderEnemy = function(_, p, r, n) return around(J.foes(), p, r, function(s) return s:GetStats():GetClass() == UnitStatsAI.UC_Commander end) end,
	FindFirstInfiltratedEnemy = function(_, p, r, n) return around(J.foes(), p, r, function(s) return count(s, n) and s:IsInfiltrating() end) end,
	FindFirstHurtSquad = function(_, p, r) return around(J.mine(), p, r, function(s) return s:GetHealthPercentage() < 0.9 end) end,
	FindFirstSquadInCombat = function(_, p, r) return around(J.mine(), p, r, function(s) return s:IsInCombat() end) end,
	FindFirstFaithful = none, FindFirstBaseEnemy = function(_, p, r) return J.foebase(p, r) end, HasUsableBodies = no,
	GetGameTime = function() return g_iGMT end, GetStartingPosition = function() return J.home() end,
	IsResearchComplete = function(_, id) return J.researched(id) end,
}, quiet)

cpu_manager = plain({
	components = { true, true, true }, player_id = 1, start_pos = Vector3f(0, 0, 0), assassinate = false, cpu_player = cpu, player_stats = my_player, m_aEnemyUnits = {},
	stats = plain({ GetAbilityID = function(_, n) return J.ability(n) end, GetBuildingID = function(_, n) return J.building(n) end, GetAddOnID = function(_, n) return n end, GetResearchID = function(_, n) return J.research(n) end, GetPlayerStats = function() return iter({ my_player, foe_player }) end, GetPlayerStatsFromID = function(_, i) return i == 1 and my_player or foe_player end, GetResearchName = function(_, i) return i end, GetAddOnName = function(_, i) return i end }, quiet),
	terrain_analyzer = plain({ HasThreat = function(_, p, r) return around(J.foes(), p, r or 20, function() return true end) ~= nil end, GetPathingDistance = function(_, a, b) return distance(a, b) end }, quiet),
	GetTierLevel = function() return J.tier() end,
	GetUnitStrength = function(_, s) return s:GetProRatedCost() / 2 end,
	GetClosestSquad = function(_, p, r, f, n) return around(J.mine(), p, r, function(s) return f(s, n) end) end,
	GetClosestSquadWithin = function(_, p, near, far, f) local s = around(J.mine(), p, far, function(s) return distance(p, s:GetPosition()) >= near and (f == nil or f(s)) end) return s and Vector3f(s:GetPosition()) or nil end, -- UA returns the place, not the squad
	FindClosestEnemy = function(_, p, r, f) return around(J.foes(), p, r, function(s) return f == nil or f(s) end) end,
	FindFirstEnemy = function(_, f, n) return first(J.foes(), function(s) return s:IsValid() and f(s, n) end) end,
	FindFirstFriendly = function(_, f, n) return first(J.mine(), function(s) return s:IsValid() and f(s, n) end) end,
	CloseEnemyUnits = function() return true end, CloseEnemyBuildings = function() return true end, CloseEnemyInfiltrators = function() return true end,
	EnemyHasUnitInfiltrators = function() return first(J.foes(), function(s) return s:IsInfiltrating() end) ~= nil end, EnemyHasBaseInfiltrators = no,
	FindClosestEnemyPlayer = function() return foe_player, distance(J.home(), J.foehome()) end, GetFirstEnemyPlayer = function() return foe_player end,
	GetDirectionToEnemy = function() local a, b = J.home(), J.foehome() local d = math.max(1, distance(a, b)) return Vector3f((b.x - a.x) / d, 0, (b.z - a.z) / d) end,
	GetArmyStrength = function() local n = 1 for s in iter(J.mine()) do n = n + s:GetProRatedCost() / 2 end return n end,
	GetArmyStrengthAtPos = function(_, p, r) local a, b = 0, 0 for s in iter(J.foes()) do if distance(p, s:GetPosition()) < r then a = a + s:GetProRatedCost() / 2 end end for s in iter(J.mine()) do if distance(p, s:GetPosition()) < r then b = b + s:GetProRatedCost() / 2 end end return a, b, b end,
	GetCriticalThreat = zero, GetCriticalSituation = zero, HQThreat = no, StrategyExists = none, IsPosOnMap = function() return true end, IsHQ = no, IsFriendly = function(_, p) return p == my_player or p == 1 end,
	IsInMelee = function(_, s) return s:IsInCombat() and not s:IsRanged() end, GetShortestPathingDistance = function(_, a, b) return distance(a, b) end,
	OccupyBunker = no, CheckOccupiedBunkers = no, AddToBunkerList = none, JumpBuilder = no, MilitaryDeepStrike = no, GetAvailableCapturers = zero, GetJumpTargets = none,
	FindClosestFriendlyBaseOrStrategicPoint = function(_, p) return J.refuge(p) end,
	DoMove = function(_, s, to, attack) if attack then s:DoAttackMove(to) else s:DoMove(to) end return true end,
}, quiet)

resource_manager = plain({ GetResourceAmount = function() return { Get = function(_, k) return J.bank(k or 0) end } end, FindFirstStrategicPoint = none, GetStrategicPointAIs = function() return iter({}) end }, quiet)
military_manager = plain({ GetSquads = function() return iter(J.mine()) end, GetBases = function() return iter({}) end, GetBaseFromID = none }, quiet)
base_manager = military_manager
-- the vehicle cap is not passed in yet: both say 0, so the scripts take their plain branch
build_manager = plain({ GetSupportCapCurrentMax = function() return 0 end, GetSupportCapLeft = function() return 0 end }, quiet)

import("core/utility.ai")
for _, n in pairs({ "aitrace", "aipushtrace", "aipoptrace", "aitraceinit", "ailog", "aitimelog", "dlg", "blg", "clg", "dcircle", "profile_start", "profile_end" }) do _G[n] = debugprint end
dbAssert = debugprint
function distance_sqr(a, b) if type(a) ~= "table" or type(b) ~= "table" then error("no position", 3) end local x, z = a.x - b.x, a.z - b.z return x * x + z * z end
function distance(a, b) return math.sqrt(distance_sqr(a, b)) end
import("core/unitstats_compat.ai")
import("core/tactics/ability.ai")
import("core/tactics/tactic.ai")
import("core/tactics/defaulttactic.ai")
import("core/tactics/infantrytactic.ai")
import("core/tactics/vehicletactic.ai")
import("core/tactics/engineertactic.ai")
import("core/tactics/commanderabilities.ai")
import("core/tactics/basetactic.ai")

function __race(name)
	import("races/" .. name .. "/loader.ai")
	local r = _G[name]()
	pcall(function() r:LoadRace(3) end)
	return r
end

-- the class UA gives this squad
function __tactic(race, squad, vehicle)
	local ok, t = pcall(function() return race:CreateTactic(squad) end)
	if ok and t ~= nil then return t end
	return vehicle and VehicleTactic(squad) or InfantryTactic(squad)
end

function __step(t, attack, x, z, time)
	g_iGMT = time
	cpu_manager.start_pos = J.home()
	local want = attack and Tactic.States.Attack or Tactic.States.Hold
	if t:GetState() ~= want then t:SetState(want) end
	t:SetTarget(Vector3f(x, 0, z), Tactic.Variant.Vector)
	t:Update()
end
