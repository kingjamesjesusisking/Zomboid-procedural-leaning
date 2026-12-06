-- KINETIC Mod Options (Build 42 native PZAPI.ModOptions). Options > Mods > KINETIC Real Motion.
-- Two settings only (one page for the whole mod; the Idles and Wall Contact pages are gone):
--   Body motion     Off / Normal / Strong   (lean, transition smoothing, upper body leads turns, walk
--                                            start/stop steps, load posture, head looks at threats)
--   Idle animations Off / Rare / Normal / Frequent (fidgets, hands on knees when exhausted, holding
--                                            injuries, moodle idles, hand on nearby walls)
-- Defaults = what the mod did before: Normal (weak lean, light smoothing, everything on) and Frequent.
--   Turn in place   on / off (standing still, the body turns to follow the camera; v0.6.3)
KineticOpt = KineticOpt or {}
KineticOpt.listeners = KineticOpt.listeners or {} -- push functions of KineticIdlesOptions / KineticWallContact

if not PZAPI or not PZAPI.ModOptions then return end

local options = PZAPI.ModOptions:create("KINETIC_Orientation", "KINETIC Real Motion")

local motion = options:addComboBox("motion2", "Body motion",
    "Lean into curves and braking, smoother transitions, upper body leading turns, real start/stop steps, posture under load, head watching threats. Off = vanilla movement.")
motion:addItem("Off", false)
motion:addItem("Normal", true)
motion:addItem("Strong", false)

local idles = options:addComboBox("idles2", "Idle animations",
    "Standing still: fidgets, hands on knees when exhausted, holding injuries, shivering / yawning by moodle, a hand on nearby walls. Never while zombies are in sight. Off = vanilla idle.")
idles:addItem("Off", false)
idles:addItem("Rare", false)
idles:addItem("Normal", false)
idles:addItem("Frequent", true)

options:addTickBox("turnInPlace", "Turn in place", true,
    "Standing still, the body turns on its feet to follow the camera after a small dead zone. Off = vanilla: the body only turns when you move or aim. Single player only for now: always off in multiplayer.")

-- PZ calls onChangeApply(newValue) BEFORE it stores the new value (MainOptions.lua,
-- gameOption.apply), so getValue() still returns the old one there. Use the value passed in.
local fresh = {}
local function value(id, default)
    if fresh[id] ~= nil then return fresh[id] end
    local o = options:getOption(id)
    local v = o and o.getValue and o:getValue()
    if v == nil then return default end
    return v
end

function KineticOpt.motion() return tonumber(value("motion2", 2)) or 2 end -- 1 off, 2 normal, 3 strong
function KineticOpt.idles() return tonumber(value("idles2", 4)) or 4 end   -- 1 off, 2 rare, 3 normal, 4 frequent
function KineticOpt.turnInPlace() return value("turnInPlace", true) ~= false end

local function push()
    if not KineticTurn then return end -- Java module missing (ZombieBuddy)
    local m = KineticOpt.motion()
    local on = m > 1
    local strength = m == 3 and 3 or 1 -- Weak (normal) / Strong
    local inertia = m == 1 and 1 or (m == 3 and 3 or 2) -- Off / Light / Medium
    local ok, err = pcall(KineticTurn.configureAll, strength, on, KineticOpt.turnInPlace(), inertia, on)
    if ok then ok, err = pcall(KineticTurn.configurePosture, on) end
    if ok then ok, err = pcall(KineticTurn.configureLook, on) end
    if ok then ok, err = pcall(KineticTurn.configureStartStop, on) end
    if not ok then print("[KINETIC] options error: " .. tostring(err)) end
end

local function pushAll()
    push()
    for _, f in ipairs(KineticOpt.listeners) do pcall(f) end
end

for _, id in ipairs({ "motion2", "idles2", "turnInPlace" }) do
    local opt = options:getOption(id)
    if opt then
        opt.onChangeApply = function(_, newValue)
            fresh[id] = newValue
            pushAll()
            fresh[id] = nil
        end
    end
end

Events.OnGameStart.Add(push)
