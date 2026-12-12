# Run by shots.py after the app is installed and the maps are in place.

def fresh(wait=16):
    sh(f"am force-stop {PKG}")
    launch(wait)

def wait_for(pattern, seconds=15):
    end = time.time() + seconds
    while time.time() < end:
        if find(pattern):
            return True
        time.sleep(1)
    print("NOT SEEN:", pattern, flush=True)
    return False

def wait_gone(pattern, seconds=60):
    """Waits until a screen without pattern shows: the emulator searches slowly."""
    rx = re.compile(pattern, re.I)
    end = time.time() + seconds
    while time.time() < end:
        found = nodes()
        if found and not any(rx.fullmatch(n.get("text", "")) or rx.fullmatch(n.get("content-desc", ""))
                             for n in found):
            return True
        time.sleep(2)
    print("STILL SEEN:", pattern, flush=True)
    return False

def swipe(x1, y1, x2, y2, ms=300):
    sh(f"input swipe {x1} {y1} {x2} {y2} {ms}")

@step("map")
def _():
    fresh(); wait_for("Search here", 30); time.sleep(6)
    shot("map"); dump("map")
    sh("cmd uimode night yes"); time.sleep(8); shot("map-night")
    sh("cmd uimode night no"); time.sleep(4)

@step("drag")
def _():
    swipe(800, 1500, 300, 900, 120); time.sleep(0.4); shot("after-fling"); time.sleep(5); shot("after-fling-settled")

@step("search")
def _():
    # From the start: a sheet that the fling opened would stay over the results
    fresh(); tap("Search here", 3); shot("search-empty"); dump("search-empty")
    # Which view the keyboard serves: typing must go to our search field, not to the map
    print(sh("dumpsys input_method | grep -E 'mServedView|mInputShown|mCurFocusedWindowClient' | head -4"), flush=True)
    type_text("starbuks"); time.sleep(8); shot("search-typo"); dump("search-typo")
    # The search key puts the places found on the map and closes the page
    sh("input keyevent 66"); wait_gone("starbuks", 90); time.sleep(3); shot("search-pins"); dump("search-pins")
    # The emulator's labels and icons come late: the quiet map (bike parking and stations only) once they have
    time.sleep(40); shot("search-pins-later")
    swipe(800, 1400, 300, 1100, 400); time.sleep(3); shot("search-moved"); dump("search-moved")
    tap("Search this area", 1); shot("search-area-busy"); wait_gone("Searching", 90); time.sleep(3)
    shot("search-area")
    # Back to the list, back to the map, then the pins cleared
    tap("Back", 4); shot("search-again"); back(3)
    tap("Clear", 3); shot("search-cleared")

@step("address")
def _():
    fresh(); tap("Search here", 3); type_text("10 downing street"); time.sleep(10); shot("address-results")
    sh("input keyevent 66"); wait_gone("10 downing street", 90); time.sleep(3); shot("address-place")

@step("chip")
def _():
    # A cold start takes the emulator about 30 s to draw the map
    fresh(30); tap("Coffee", 15); shot("chip"); dump("chip"); tap("Clear", 3)

@step("place")
def _():
    sh(f"am start -a android.intent.action.VIEW -d 'geo:51.5081,-0.1281?q=51.5081,-0.1281(National Gallery)' {PKG}")
    wait_for(r"National Gallery.*", 40); time.sleep(3); shot("place"); dump("place")
    # Left open: a swipe down from the top can close the sheet, and Directions is at the top
    # From the title: at 1900 the swipe can start on the map above a short sheet
    swipe(540, 2050, 540, 700, 400); time.sleep(3); shot("place-full")

@step("directions")
def _():
    tap("Directions", 12, text_only=True); shot("directions"); dump("directions")
    # The route's card (time and distance) once the emulator has found the route
    wait_for(r".*\d+ min.*", 60); time.sleep(2)
    swipe(540, 1900, 540, 900, 400); time.sleep(3); shot("directions-full"); dump("directions-full")
    # Start stays at the bottom. A swipe down here closed the card, and the tap then fell on the map
    # A tap while the app's UI thread is busy can be lost (v5.5.0-22): tap again until our panels show
    wait_for("Start|Go", 30)
    for _ in range(3):
        if not tap("Start|Go", 5) or wait_for("Stop navigation", 20):
            break
    shot("navigation"); dump("navigation")
    time.sleep(6); shot("navigation-later")
    tap("Stop navigation", 4); wait_gone("Stop navigation", 30); shot("navigation-stopped")

@step("departures")
def _():
    # King's Cross St. Pancras from search, then the sheet pulled up to its departure board
    fresh(); tap("Search here", 3); type_text("kings cross st pancras"); time.sleep(10)
    shot("station-results"); dump("station-results")
    # Whether the field kept focus once results came in
    print(sh("dumpsys input_method | grep -E 'mServedView|mInputShown' | head -3; "
             "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' | head -2"), flush=True)
    tap(r"King.s Cross.*", 8); shot("station-sheet"); dump("station-sheet")
    swipe(540, 2000, 540, 800, 400); time.sleep(8); shot("departures"); dump("departures")
    back(); back(); back()

@step("transit")
def _():
    # Trafalgar Square to King's Cross: TfL should offer the Tube and buses
    sh(f"am start -a android.intent.action.VIEW -d 'geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)' {PKG}")
    # The sheet's title can be "London King's Cross" or "King's Cross St Pancras"
    wait_for(r".*King.s Cross.*", 40); time.sleep(3); tap("Directions", 8, text_only=True)
    # TfL's card, not the car route's card that stays until the sheet is rebuilt (its "(5:20 AM)" matched)
    # TfL's journeys read "6:20 AM – 6:49 AM"; its attribution is below them, off the screen
    tap("Public transport", 10)
    wait_for(r".*\d:\d{2}.* – .*\d:\d{2}.*|TfL .*|No connection to TfL|Try again", 60)
    time.sleep(3); shot("transit"); dump("transit")
    tap(r".*\d:\d{2}.* – .*\d:\d{2}.*", 4); shot("transit-legs")
    swipe(540, 1900, 540, 700, 400); time.sleep(3); shot("transit-full")
    # Lines and labels come last on the emulator's software GPU
    tap("Show on map", 12); shot("transit-on-map")
    tap("Driving|Car", 4); back(); back()

@step("menu")
def _():
    fresh(); tap("Menu", 4); shot("menu"); dump("menu")
    tap("All tools", 4); shot("menu-all"); back()
    tap("Map layers", 3); shot("layers"); dump("layers")
    tap("Public transport", 8); shot("layers-transit")
    back(); time.sleep(4); shot("transit-map")
    tap("Map layers", 3); tap("Public transport", 4); back()
    tap("Map layers", 3); tap("More map settings", 5); shot("configure-map"); back()
