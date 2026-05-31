// ============================================================
//  SECUREHOME PRO — JavaFX 3D Smart-Home Security Panel
//  SecurityFX.java — main application & UI
//
//  Layout:
//    ┌─ Header: brand · clock · status banner ─────────────────┐
//    ├─ Left  : zone status grid (19 devices)                  ┤
//    │                                                          │
//    │  Centre: 3D floor plan (white walls, brown doors,       │
//    │           black windows, hanging bulbs that actually     │
//    │           emit light, AC units, furniture, smoke discs)  │
//    │                                                          │
//    │  Right : control panel — arm modes, PIN keypad,          │
//    │           system actions                                 │
//    │                                                          │
//    └─ Bottom: severity-coloured event log ──────────────────┘
//
//  Coordinate system in the 3D scene (metres):
//     X →  east  (0..14)
//     Y →  height — JavaFX +Y is DOWN, so walls extend UP into
//                   the −Y direction (ceiling at y = −2.4)
//     Z →  south (0..10)
// ============================================================

import javafx.animation.*;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.effect.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.paint.*;
import javafx.scene.shape.*;
import javafx.scene.text.*;
import javafx.scene.transform.*;
import javafx.stage.*;
import javafx.util.Duration;
import javafx.scene.shape.*;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class SecurityFX extends Application implements AlarmSystem.PanelListener {


    // Dark UI chrome
    private static final String C_BG       = "#f5f7ff";
    private static final String C_PANEL    = "#0C1322";
    private static final String C_PANEL_2  = "#101D33";
    private static final String C_BORDER   = "#1E3559";
    private static final String C_BORDER_HI= "#2F66BF";
    private static final String C_CYAN     = "#22D3EE";
    private static final String C_GREEN    = "#34E89E";
    private static final String C_AMBER    = "#FFB628";
    private static final String C_RED      = "#FF3D5C";
    // private static final String C_VIOLET   = "#A78BFA";
    private static final String C_TEXT     = "#E2EAF7";
    private static final String C_DIM      = "#5E789C";

    // 3D world materials
    private static final Color M_FLOOR     = Color.web("#2A2D33");
    private static final Color M_WALL_OUT  = Color.web("#5f6368");
    private static final Color M_WALL_IN   = Color.web("#2A2D33");
    private static final Color M_WALL_TRIM = Color.web("#C8C4BB");
    private static final Color M_DOOR      = Color.web("#3F4751");
    private static final Color M_DOOR_INT  = Color.web("#5C6470");
    private static final Color M_WINDOW    = Color.web("#7DB8E0");
    private static final Color M_WINDOW_FRM= Color.web("#2A2D33");
    private static final Color M_BULB_ON   = Color.web("#FFE7A0");
    private static final Color M_BULB_OFF  = Color.web("#C8C2B5");
    private static final Color M_AC_BODY   = Color.web("#FFFFFF");
    private static final Color M_AC_ON     = Color.web("#3FA9FF");
    private static final Color M_SMOKE     = Color.web("#F5F5F0");
    private static final Color M_SKY       = Color.web("#D8E6F0");   // soft cool sky

    private static final Color FX_CYAN  = Color.web(C_CYAN);
    private static final Color FX_GREEN = Color.web(C_GREEN);
    private static final Color FX_AMBER = Color.web(C_AMBER);
    private static final Color FX_RED   = Color.web(C_RED);
    private static final Color FX_DIM   = Color.web(C_DIM);

    // ── Domain ──────────────────────────────────────────────
    private final AlarmSystem panel = new AlarmSystem();

    // ── UI references ───────────────────────────────────────
    private Label  brandLabel, modeLabel, clockLabel, statusBigLabel,
            countdownLabel, hintLabel;
    private HBox   statusBar;
    private GridPane zoneGrid;
    private TextFlow eventFlow;
    private ScrollPane eventScroll;
    private Map<String, ZoneRow> zoneRowMap = new LinkedHashMap<>();

    // ── 3D scene ────────────────────────────────────────────
    private Group  world3D;
    private PerspectiveCamera camera;

    private Rotate camRotX = new Rotate(-35, Rotate.X_AXIS);
    private Rotate camRotY = new Rotate( 30, Rotate.Y_AXIS);
    private Translate camDolly = new Translate(0, 0, -28);
    private Map<String, Sensor3DMarker> markers = new LinkedHashMap<>();
    // Physical door / window groups keyed by zoneId so the sensor markers
    // can animate them open/closed when the user toggles state.
    private Map<String, Group>  doorGroups   = new LinkedHashMap<>();
    private Map<String, Group>  windowGroups = new LinkedHashMap<>();
    private Map<String, Rotate> doorHinges   = new LinkedHashMap<>();
    private Map<String, Translate> windowSlides = new LinkedHashMap<>();
    private Box   floorBox;

    // ── PIN buffer & arm-mode selection ────────────────────
    private final StringBuilder pinBuf = new StringBuilder();
    private Label pinDisplayLabel;
    private AlarmSystem.ArmMode pendingArmMode = AlarmSystem.ArmMode.STAY;
    private Label[] armModeButtons;

    // ── Animation ───────────────────────────────────────────
    private Timeline clockTL, alarmFlashTL;
    private boolean  flashState = false;

    // ════════════════════════════════════════════════════════
    //  ENTRY POINT
    // ════════════════════════════════════════════════════════
    @Override
    public void start(Stage stage) throws Exception {
        panel.setListener(this);

        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color:" + C_BG + ";");
        root.setTop(buildHeader());
        root.setLeft(buildZonePanel());
        root.setCenter(build3DCenter());
        root.setRight(buildControlPanel());
        root.setBottom(buildEventLog());

        Scene scene = new Scene(root, 1480, 880, Color.web(C_BG));
        attachStylesheet(scene);

        stage.setTitle("SecureHome Pro — Smart-Home Security Panel");
        stage.setMinWidth(1280);
        stage.setMinHeight(820);
        stage.setScene(scene);
        stage.show();

        startClock();
        refreshZoneRows();
        refreshLog();
        onStateChanged(panel.getState(), panel.getArmMode());

        // Initial light states already set in seedSensors() — sync 3D
        for (Sensor3DMarker m : markers.values()) m.refresh();
    }

    // ════════════════════════════════════════════════════════
    //  HEADER
    // ════════════════════════════════════════════════════════
    // ════════════════════════════════════════════════════════
    //  HEADER — single compact row (logo · brand · status · clock)
    // ════════════════════════════════════════════════════════
    private Node buildHeader() {
        HBox bar = new HBox(14);
        bar.setPadding(new Insets(6, 18, 6, 16));
        bar.setMinHeight(48);
        bar.setMaxHeight(54);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setStyle("-fx-background-color:" + C_PANEL + ";"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:0 0 1 0;");

        Region logoMark = buildLogoMark();
        brandLabel = label("SECUREHOME  PRO", "title-brand");
        applyGlow(brandLabel, FX_CYAN, 10);

        // Vertical divider
        Region div1 = sep();

        // Status — compact, inline with the rest
        statusBigLabel = label("● READY", "status-big");
        modeLabel      = label("MODE: OFF", "status-mode");
        countdownLabel = label("", "countdown");
        countdownLabel.setVisible(false);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // hintLabel = label("Click device · Drag empty space to orbit · Wheel to zoom", "panel-hint");

        clockLabel = label("00:00:00", "clock");
        applyGlow(clockLabel, FX_CYAN, 6);

        // statusBar field still used by alarm-flash code — alias to the same bar
        statusBar = bar;

        bar.getChildren().addAll(logoMark, brandLabel, div1,
                statusBigLabel, modeLabel, countdownLabel,
                spacer, sep(), clockLabel);
        return bar;
    }

    private Region buildLogoMark() {
        Pane p = new Pane();
        p.setPrefSize(28, 28);
        // Scaled-down hexagon (was 40x40, now 28x28)
        Polygon hex = new Polygon(14,1.4, 26.6,7.7, 26.6,20.3, 14,26.6, 1.4,20.3, 1.4,7.7);
        hex.setFill(Color.TRANSPARENT);
        hex.setStroke(FX_CYAN);
        hex.setStrokeWidth(1.5);
        Polygon innerHex = new Polygon(14,6.3, 21.7,9.8, 21.7,18.2, 14,21.7, 6.3,18.2, 6.3,9.8);
        innerHex.setFill(Color.web(C_CYAN, 0.08));
        innerHex.setStroke(Color.web(C_CYAN, 0.35));
        innerHex.setStrokeWidth(1);
        Line a = new Line(9.1, 14.7, 13.3, 18.9); a.setStroke(FX_CYAN); a.setStrokeWidth(1.7);
        Line b = new Line(13.3, 18.9, 18.9, 9.8); b.setStroke(FX_CYAN); b.setStrokeWidth(1.7);
        DropShadow ds = new DropShadow(7, FX_CYAN); ds.setSpread(0.3);
        hex.setEffect(ds);
        p.getChildren().addAll(hex, innerHex, a, b);
        return p;
    }

    private Region sep() {
        Region r = new Region();
        r.setPrefSize(1, 22);
        r.setStyle("-fx-background-color:" + C_BORDER + ";");
        return r;
    }

    // ════════════════════════════════════════════════════════
    //  LEFT — ZONE STATUS GRID
    // ════════════════════════════════════════════════════════
    private Node buildZonePanel() {
        VBox box = new VBox(0);
        box.setPrefWidth(320);
        box.setMinWidth(200);
        box.setStyle("-fx-background-color:" + C_PANEL + ";"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:0 1 0 0;");

        HBox hdr = new HBox(8);
        hdr.setPadding(new Insets(11, 14, 11, 14));
        hdr.setAlignment(Pos.CENTER_LEFT);
        hdr.setStyle("-fx-background-color:" + C_PANEL_2 + ";"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:0 0 1 0;");
        Label t  = label("DEVICES", "panel-title");
        Label sb = label(panel.getSensors().size() + " ENROLLED", "panel-sub");
        Region sp = new Region(); HBox.setHgrow(sp, Priority.ALWAYS);
        hdr.getChildren().addAll(t, sp, sb);

        zoneGrid = new GridPane();
        zoneGrid.setStyle("-fx-background-color:" + C_PANEL + ";");

        ScrollPane scroll = new ScrollPane(zoneGrid);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:" + C_PANEL + ";"
                + "-fx-background-color:" + C_PANEL + ";"
                + "-fx-border-color:transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        int row = 0;
        for (Sensor s : panel.getSensors()) {
            ZoneRow zr = new ZoneRow(s);
            zoneRowMap.put(s.getZoneId(), zr);
            zoneGrid.add(zr.node, 0, row++);
        }

        box.getChildren().addAll(hdr, scroll);
        return box;
    }

    // ════════════════════════════════════════════════════════
    //  CENTRE — 3D FLOOR-PLAN VIEWPORT
    //
    // ════════════════════════════════════════════════════════
    private Node build3DCenter() {
        StackPane wrap = new StackPane();
        wrap.setStyle("-fx-background-color:" + C_BG + ";");
        wrap.setMinSize(400, 300);

        // ── World ───────────────────────────────────────────
        world3D = new Group();
        world3D.setDepthTest(DepthTest.ENABLE);

        buildHouseGeometry();
        buildFurniture();
        buildSensorMarkers();
        buildLights();

        // Re-centre world over its geometric centre so orbit feels natural
        world3D.getTransforms().add(new Translate(-7, 0, -5));

        // ── Camera rig: yaw → pitch → dolly ─────────────────
        camera = new PerspectiveCamera(true);
        camera.setFieldOfView(40);
        camera.setNearClip(0.1);
        camera.setFarClip(500);
        camera.getTransforms().add(camDolly);

        Group cameraRig = new Group();
        cameraRig.getTransforms().addAll(camRotY, camRotX);
        cameraRig.getChildren().add(camera);

        Group root3D = new Group(world3D, cameraRig);
        root3D.setDepthTest(DepthTest.ENABLE);

        SubScene sub = new SubScene(root3D, 100, 100, true, SceneAntialiasing.BALANCED);
        sub.setFill(M_SKY);
        sub.setCamera(camera);
        sub.widthProperty().bind(wrap.widthProperty());
        sub.heightProperty().bind(wrap.heightProperty());

        // ── Mouse pick + camera orbit logic ─────────────────

        final double[] drag      = new double[2];
        final boolean[] orbiting = {false};

        wrap.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            drag[0] = e.getSceneX();
            drag[1] = e.getSceneY();

            Node hit3D = null;
            if (e.getPickResult() != null
                    && e.getPickResult().getIntersectedNode() instanceof javafx.scene.shape.Shape3D) {
                hit3D = e.getPickResult().getIntersectedNode();
            }

            Object tgt = e.getTarget();
            boolean targetIsHud = (tgt instanceof Node)
                    && !(tgt instanceof javafx.scene.shape.Shape3D)
                    && !(tgt instanceof SubScene)
                    && hit3D == null;
            if (targetIsHud) {
                orbiting[0] = false;
                return;
            }

            if (hit3D != null && hit3D.getUserData() instanceof String) {
                String ud = (String) hit3D.getUserData();
                if (ud.startsWith("Z")) {
                    orbiting[0] = false;
                    panel.activateSensor(ud);
                    refreshAll();
                    e.consume();
                    wrap.requestFocus();
                    return;
                }
            }

            orbiting[0] = true;
            wrap.requestFocus();
        });

        wrap.addEventFilter(MouseEvent.MOUSE_DRAGGED, e -> {
            if (!orbiting[0]) return;
            double dx = e.getSceneX() - drag[0];
            double dy = e.getSceneY() - drag[1];
            camRotY.setAngle(camRotY.getAngle() + dx * 0.35);
            double newX = camRotX.getAngle() - dy * 0.30;
            camRotX.setAngle(Math.max(-88, Math.min(-5, newX)));
            drag[0] = e.getSceneX();
            drag[1] = e.getSceneY();
        });

        // Smooth wheel zoom
        final Timeline[] scrollTL = {null};
        wrap.addEventFilter(ScrollEvent.SCROLL, e -> {
            double current = camDolly.getZ();
            double step    = e.getDeltaY() * 0.10;
            double target  = clamp(current + step, -55, -8);
            if (scrollTL[0] != null) scrollTL[0].stop();
            scrollTL[0] = new Timeline(new KeyFrame(Duration.millis(160),
                    new KeyValue(camDolly.zProperty(), target, Interpolator.EASE_OUT)));
            scrollTL[0].play();
            e.consume();
        });

        // ── HUD overlay
        VBox tl = new VBox(2);
        tl.setPadding(new Insets(12, 14, 12, 14));
        tl.setMouseTransparent(true);
        tl.setPickOnBounds(false);
        tl.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        tl.getChildren().addAll(
                label("3D FLOOR PLAN", "hud-title"),
                label("Click device · Drag empty space to orbit · Wheel to zoom", "hud-sub"));
        StackPane.setAlignment(tl, Pos.TOP_LEFT);

        HBox tr = new HBox(6);
        tr.setPadding(new Insets(11, 14, 11, 11));
        tr.setAlignment(Pos.TOP_RIGHT);
        tr.setPickOnBounds(false);

        tr.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        tr.getChildren().addAll(
                viewBtn("ISO",   () -> animateCamera(30, -35, -28)),
                viewBtn("TOP",   () -> animateCamera( 0, -88, -32)),
                viewBtn("FRONT", () -> animateCamera( 0, -18, -28)),
                viewBtn("SIDE",  () -> animateCamera(90, -20, -28)));
        StackPane.setAlignment(tr, Pos.TOP_RIGHT);

        // ════════════════════════════════════════════════════════
        //  SMOKE PALETTE — drag source.
        VBox smokePalette = buildSmokePalette();
        smokePalette.setPickOnBounds(false);
        smokePalette.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        StackPane.setAlignment(smokePalette, Pos.BOTTOM_LEFT);
        StackPane.setMargin(smokePalette, new Insets(0, 0, 14, 14));

        wrap.getChildren().addAll(sub, tl, tr, smokePalette);

        // Drag-and-drop wiring on the 3D viewport.

        wrap.addEventFilter(javafx.scene.input.DragEvent.DRAG_OVER, e -> {
            if (e.getDragboard().hasString()
                    && "smoke".equals(e.getDragboard().getString())) {
                e.acceptTransferModes(javafx.scene.input.TransferMode.COPY);
                e.consume();
            }
        });
        wrap.addEventFilter(javafx.scene.input.DragEvent.DRAG_DROPPED, e -> {
            if (e.getDragboard().hasString()
                    && "smoke".equals(e.getDragboard().getString())) {
                double dropX = 7.0, dropZ = 5.0;   // fallback: house centre
                javafx.scene.input.PickResult pr = e.getPickResult();

                if (pr != null
                        && pr.getIntersectedNode() instanceof javafx.scene.shape.Shape3D
                        && pr.getIntersectedPoint() != null) {
                    javafx.geometry.Point3D local   = pr.getIntersectedPoint();
                    javafx.geometry.Point3D inScene = pr.getIntersectedNode().localToScene(local);
                    javafx.geometry.Point3D inWorld = world3D.sceneToLocal(inScene);
                    dropX = inWorld.getX();
                    dropZ = inWorld.getZ();
                }
                releaseSmokeAt(dropX, dropZ);
                e.setDropCompleted(true);
                e.consume();
            }
        });
        return wrap;
    }

    private double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private Label viewBtn(String text, Runnable r) {
        Label l = new Label(text);
        l.setStyle(viewBtnStyle(false));
        l.setOnMouseClicked(e -> r.run());
        l.setOnMouseEntered(e -> l.setStyle(viewBtnStyle(true)));
        l.setOnMouseExited (e -> l.setStyle(viewBtnStyle(false)));
        return l;
    }
    private String viewBtnStyle(boolean hover) {
        return "-fx-text-fill:" + C_CYAN + ";"
                + "-fx-background-color:" + (hover ? C_BORDER_HI : C_PANEL_2) + "C0;"
                + "-fx-border-color:" + (hover ? C_CYAN : C_BORDER) + ";"
                + "-fx-border-width:1;-fx-padding:5 11 5 11;"
                + "-fx-font-family:'Consolas','Courier New';"
                + "-fx-font-size:10;-fx-font-weight:bold;-fx-cursor:hand;";
    }




    // ════════════════════════════════════════════════════════
    //  3D HOUSE GEOMETRY
    private final double H = 2.4;     // wall height
    private final double T = 0.16;    // wall thickness

    private void buildHouseGeometry() {
        // ── Floor (warm dark wood) ────────────────────────────
        floorBox = new Box(14, 0.1, 10);
        floorBox.setTranslateX(7);
        floorBox.setTranslateY(0.05);
        floorBox.setTranslateZ(5);
        PhongMaterial floorMat = new PhongMaterial();
        floorMat.setDiffuseColor(M_FLOOR);
        floorMat.setSpecularPower(35);
        floorBox.setMaterial(floorMat);
        world3D.getChildren().add(floorBox);

        // ── OUTER perimeter walls ─────────────────────────────
        // Front wall (Z=0) — split for front door at X=6.5..7.5
        addWall( 0,    0,    6.5, T, M_WALL_OUT);
        addWall( 7.5,  0,    6.5, T, M_WALL_OUT);
        // Back wall (Z=10) — split for back door at X=10.5..11.5
        addWall( 0,   10,    10.5, T, M_WALL_OUT);
        addWall(11.5, 10,    2.5,  T, M_WALL_OUT);
        // West wall (X=0)
        addWallVert(0, 0, 10, T, M_WALL_OUT);
        // East wall (X=14) — split for the interior walk-through between
        // the house and the garage at Z=3..5.
        addWallVert(14, 0,  3, T, M_WALL_OUT);
        addWallVert(14, 5,  5, T, M_WALL_OUT);
        // Garage outer walls (separate small box east of main house)
        addWall(14,    3,   3.5, T, M_WALL_OUT);
        addWall(14,    8,   3.5, T, M_WALL_OUT);
        // Outer east wall at X=17.5 — split to leave a 2-m opening at
        // Z=4..6 for the real roll-up garage door that the car drives
        // through. This is the actual garage door, opening to outside.
        addWallVert(17.5, 3, 1, T, M_WALL_OUT);   // top piece    Z=3..4
        addWallVert(17.5, 6, 2, T, M_WALL_OUT);   // bottom piece Z=6..8

        // ── INTERIOR partitions ───────────────────────────────
        // East-west wall at Z=5, with three doorway gaps:
        //   Master BR door  → gap X=2.5..3.5
        //   Dining   door   → gap X=7..8
        //   Bedroom 2 door  → gap X=10.5..11.5
        addWall( 0,    5,    2.5, T, M_WALL_IN);   // LR → corridor
        addWall( 3.5,  5,    3.5, T, M_WALL_IN);   // corridor wall
        addWall( 8,    5,    2.5, T, M_WALL_IN);   // dining → BR2 wall
        addWall(11.5,  5,    2.5, T, M_WALL_IN);   // BR2 east wall
        // North-south partitions
        addWallVert( 4,  0, 5, T, M_WALL_IN);
        // X=10 wall (entry → kitchen) split for a doorway at Z=2..3
        // so the kitchen is actually reachable from the entry hall.
        addWallVert(10,  0, 2, T, M_WALL_IN);
        addWallVert(10,  3, 2, T, M_WALL_IN);
        addWallVert( 4,  5, 3, T, M_WALL_IN);
        addWallVert(10,  5, 5, T, M_WALL_IN);     // dining ↔ BR2 vertical wall (full Z=5..10)

        // Skirting trim (subtle visual interest at base of every wall)
        addSkirting();

        // ── DOORS
        addDoor("Z01",  7,    0,   1.0, 2.0, 0.06, M_DOOR,        true);   // front
        addDoor("Z02", 11,   10,   1.0, 2.0, 0.06, M_DOOR,        false);  // back  (hinged on right)
        // Garage roll-up — sits on the OUTER east wall (X=17.5) inside
        // the 2-m opening, so the car drives in from outside.
        addGarageDoor("Z03", 17.5, 5.0, 2.0, 2.2, 0.08);
        // Internal doors — not sensors, just static, centred in their gaps
        addStaticDoor(  3.0,  5.0, 0.9, 2.0, 0.05, M_DOOR_INT);  // master   (gap X=2.5..3.5)
        addStaticDoor(  7.5,  5.0, 0.9, 2.0, 0.05, M_DOOR_INT);  // dining   (gap X=7..8)
        addStaticDoor( 11.0,  5.0, 0.9, 2.0, 0.05, M_DOOR_INT);  // BR2      (gap X=10.5..11.5)
        addStaticDoor( 10.0,  2.5, 0.05,2.0, 0.9, M_DOOR_INT); // entry → kitchen (vertical wall; thickness 0.05 along X, width 0.9 along Z)

        // Door handles
        addHandle(  7.4,  0.05);   // front
        addHandle( 11.4,  9.95);   // back
        addHandle(  3.4,  5.0);    // master
        addHandle(  7.9,  5.0);    // dining
        addHandle( 11.4,  5.0);    // BR2
        addHandle( 10.0,  2.9);    // entry → kitchen (handle near Z=2.9, on the door face)

        // ── WINDOWS (each tied to a sensor zoneId) ──────────────
        addWindow("Z04",  2.0, 0,    1.4, 1.0, 0.04);   // LR front
        addWindow("Z05", 11.0, 0,    1.4, 1.0, 0.04);   // Kitchen front
        addWindow("Z06",  2.0, 10,   1.4, 1.0, 0.04);   // Master back
        addWindow("Z07", 12.5, 10,   1.4, 1.0, 0.04);   // BR2 back (clear of back door)

        // ── ROOM LABELS on floor ────────────────────────────────
//        addRoomLabel("LIVING ROOM",    2.0, 2.5);
//        addRoomLabel("ENTRY",          7.0, 2.5);
//        addRoomLabel("KITCHEN",       12.0, 2.5);
//        addRoomLabel("MASTER BEDROOM", 2.0, 7.5);
//        addRoomLabel("DINING",         7.0, 7.0);
//        addRoomLabel("BEDROOM 2",     12.0, 7.5);
//        addRoomLabel("GARAGE",        15.75, 5.5);
    }

    /** Horizontal wall along X — sw,z is south-west corner; len is X length. */
    private void addWall(double swX, double swZ, double lenX, double thick, Color color) {
        Box wall = new Box(lenX, H, thick);
        wall.setTranslateX(swX + lenX / 2);
        wall.setTranslateY(-H / 2);
        wall.setTranslateZ(swZ + thick / 2);
        wall.setMaterial(matPhong(color, 0.05));
        world3D.getChildren().add(wall);
    }

    /** Vertical wall along Z — swX,swZ is south-west corner; lenZ is Z length. */
    private void addWallVert(double swX, double swZ, double lenZ, double thick, Color color) {
        Box wall = new Box(thick, H, lenZ);
        wall.setTranslateX(swX + thick / 2);
        wall.setTranslateY(-H / 2);
        wall.setTranslateZ(swZ + lenZ / 2);
        wall.setMaterial(matPhong(color, 0.05));
        world3D.getChildren().add(wall);
    }

    private void addSkirting() {
        // Just decorative thin trim rings along the base — outline of the floor
        Box[] trims = {
                // outer perimeter trim along the floor edge
                createTrim(0,   0,    14, 0.02, true),
                createTrim(0,  10,    14, 0.02, true),
                createTrim(0,   0,    10, 0.02, false),
                createTrim(14,  0,    10, 0.02, false),
        };
        for (Box b : trims) world3D.getChildren().add(b);
    }
    private Box createTrim(double swX, double swZ, double len, double height, boolean alongX) {
        Box b;
        if (alongX) {
            b = new Box(len, height, 0.02);
            b.setTranslateX(swX + len / 2);
            b.setTranslateZ(swZ);
        } else {
            b = new Box(0.02, height, len);
            b.setTranslateX(swX);
            b.setTranslateZ(swZ + len / 2);
        }
        b.setTranslateY(-height / 2);
        b.setMaterial(matPhong(M_WALL_TRIM, 0));
        return b;
    }

    /**
     * Builds an animated door tied to a sensor zoneId. The door is parented
     * to a Group whose pivot is the hinge edge, so a single Rotate around
     * Y opens or closes it smoothly (RotateTransition handles the timing).
     *
     * @param zoneId    sensor zone this door belongs to (Z01..)
     * @param cx        door centre X
     * @param cz        door centre Z
     * @param w         door width
     * @param h         door height
     * @param d         door thickness
     * @param color     door diffuse colour
     * @param hingeLeft true → hinge on the −X edge of the door (door swings to the right)
     */
    private void addDoor(String zoneId, double cx, double cz,
                         double w, double h, double d,
                         Color color, boolean hingeLeft) {
        Box slab = new Box(w, h, d);
        slab.setTranslateX(hingeLeft ?  w / 2 : -w / 2);
        slab.setTranslateY(-h / 2);

        PhongMaterial m = new PhongMaterial();
        m.setDiffuseColor(color);
        m.setSpecularColor(Color.web("#FFCB8A"));
        m.setSpecularPower(30);
        slab.setMaterial(m);

        // Tag with zone — so clicking the door itself toggles the sensor
        // (camera-orbit logic checks userData and skips orbit on click).
        slab.setUserData(zoneId);
        slab.setCursor(Cursor.HAND);
        slab.setOnMousePressed(e -> {
            panel.activateSensor(zoneId);
            refreshAll();
            e.consume();
        });

        Box handle = new Box(0.06, 0.04, 0.08);
        handle.setTranslateX(hingeLeft ? w - 0.12 : -(w - 0.12));
        handle.setTranslateY(-h / 2);
        handle.setTranslateZ(d / 2 + 0.04);
        handle.setMaterial(matPhong(Color.web("#D4AF37"), 0.6));
        handle.setMouseTransparent(true);

        Group g = new Group(slab, handle);
        Rotate hinge = new Rotate(0, 0, 0, 0, Rotate.Y_AXIS);
        g.getTransforms().add(hinge);
        g.setTranslateX(hingeLeft ? cx - w / 2 : cx + w / 2);
        g.setTranslateZ(cz);

        doorGroups.put(zoneId, g);
        doorHinges.put(zoneId, hinge);
        world3D.getChildren().add(g);
    }

    /** Non-animated decorative door (e.g. interior bath/bedroom doors). */
    private void addStaticDoor(double cx, double cz, double w, double h, double d, Color color) {
        Box door = new Box(w, h, d);
        door.setTranslateX(cx);
        door.setTranslateY(-h / 2);
        door.setTranslateZ(cz);
        PhongMaterial m = new PhongMaterial();
        m.setDiffuseColor(color);
        m.setSpecularColor(Color.web("#FFCB8A"));
        m.setSpecularPower(30);
        door.setMaterial(m);
        door.setMouseTransparent(true);
        world3D.getChildren().add(door);
    }

    private void addHandle(double x, double z) {
        Sphere s = new Sphere(0.05);
        s.setTranslateX(x);
        s.setTranslateY(-1.1);
        s.setTranslateZ(z);
        s.setMaterial(matPhong(Color.web("#D4AF37"), 0.5));
        s.setMouseTransparent(true);   // decorative — never block sensor clicks
        world3D.getChildren().add(s);
    }

    /**
     * Builds an animated garage door — a roll-up that slides upward when
     * opened. The door is a thin box oriented along Z (since the garage
     * opening is on the east-facing wall at X=14, Z from 3 to 5).
     *
     * @param zoneId  sensor zone (Z03)
     * @param cx      door centre X (sits in the wall plane)
     * @param cz      door centre Z (centre of the opening)
     * @param wAlongZ width measured along the Z-axis
     * @param h       door height
     * @param d       door thickness (along X)
     */
    private void addGarageDoor(String zoneId, double cx, double cz,
                               double wAlongZ, double h, double d) {
        // Door slab — narrow on X (the wall plane), tall on Y, wide on Z.
        // Local var name `doorPanel` so it doesn't shadow the AlarmSystem
        // field `panel`.
        Box doorPanel = new Box(d, h, wAlongZ);
        doorPanel.setTranslateY(-h / 2);

        // Garage doors are usually painted aluminium / grey rather than
        // the dark wood of an interior door.
        PhongMaterial m = new PhongMaterial();
        m.setDiffuseColor(Color.web("#A8AAB0"));
        m.setSpecularColor(Color.web("#E0E2E8"));
        m.setSpecularPower(60);
        doorPanel.setMaterial(m);

        // Horizontal slats — cosmetic, three darker strips at varying
        // heights, so the door reads as a roll-up not a flat slab.
        Group decoratives = new Group();
        for (int i = 1; i <= 3; i++) {
            Box slat = new Box(d + 0.005, 0.02, wAlongZ * 0.95);
            slat.setTranslateY(-h * i / 4.0);
            slat.setMaterial(matPhong(Color.web("#6E7078"), 0));
            slat.setMouseTransparent(true);
            decoratives.getChildren().add(slat);
        }

        // Tag for click handling.
        doorPanel.setUserData(zoneId);
        doorPanel.setCursor(Cursor.HAND);
        doorPanel.setOnMousePressed(e -> {
            panel.activateSensor(zoneId);
            refreshAll();
            e.consume();
        });

        // Wrap in a Group + Translate so we can animate the door sliding
        // upward when opened (roll-up style).
        Translate slide = new Translate(cx, 0, cz);
        Group g = new Group(doorPanel, decoratives);
        g.getTransforms().add(slide);

        // Reuse the windowSlides map for animation (same up/down semantics).
        windowSlides.put(zoneId, slide);
        windowGroups.put(zoneId, g);
        world3D.getChildren().add(g);
    }

    /**
     * Builds an animated window tied to a sensor zoneId. The inner glass pane
     * is parented to a Group with a Translate, so opening slides the pane
     * sideways. Frame stays put.
     */
    private void addWindow(String zoneId, double cx, double cz, double w, double h, double d) {
        // ── STATIC outer frame (stays put when window opens) ──
        // Build it as four thin bars around the opening rather than one
        // solid block — that way when the glass slides up there's a
        // visible "hole" instead of a brown panel behind it.
        double frameThick = 0.05;
        // Top bar
        Box top = new Box(w + 0.16, frameThick, d * 1.4);
        top.setTranslateX(cx); top.setTranslateY(-1.5 - h / 2 - frameThick / 2); top.setTranslateZ(cz);
        top.setMaterial(matPhong(M_WINDOW_FRM, 0));
        top.setMouseTransparent(true);
        // Bottom bar
        Box bot = new Box(w + 0.16, frameThick, d * 1.4);
        bot.setTranslateX(cx); bot.setTranslateY(-1.5 + h / 2 + frameThick / 2); bot.setTranslateZ(cz);
        bot.setMaterial(matPhong(M_WINDOW_FRM, 0));
        bot.setMouseTransparent(true);
        // Left bar
        Box lft = new Box(frameThick, h + 0.16, d * 1.4);
        lft.setTranslateX(cx - w / 2 - frameThick / 2); lft.setTranslateY(-1.5); lft.setTranslateZ(cz);
        lft.setMaterial(matPhong(M_WINDOW_FRM, 0));
        lft.setMouseTransparent(true);
        // Right bar
        Box rgt = new Box(frameThick, h + 0.16, d * 1.4);
        rgt.setTranslateX(cx + w / 2 + frameThick / 2); rgt.setTranslateY(-1.5); rgt.setTranslateZ(cz);
        rgt.setMaterial(matPhong(M_WINDOW_FRM, 0));
        rgt.setMouseTransparent(true);
        world3D.getChildren().addAll(top, bot, lft, rgt);

        // ── SLIDING sash (glass + mullions move together) ──
        // The glass and its cross-bars are children of one Group with a
        // Translate transform, so they animate as a single unit when
        // the window opens.
        Box glass = new Box(w * 0.95, h * 0.95, d);
        PhongMaterial gm = new PhongMaterial();
        gm.setDiffuseColor(M_WINDOW);
        gm.setSpecularColor(Color.web("#A0D8FF"));
        gm.setSpecularPower(80);
        glass.setMaterial(gm);
        glass.setTranslateY(-1.5);

        // Cross-bar mullions — slim metal grey to read clearly as window
        // dividers rather than wood blocks.
        Color mullionColor = Color.web("#888888");
        Box cv = new Box(0.025, h * 0.95, d * 1.05);
        cv.setTranslateY(-1.5);
        cv.setMaterial(matPhong(mullionColor, 0.4));
        cv.setMouseTransparent(true);
        Box ch = new Box(w * 0.95, 0.025, d * 1.05);
        ch.setTranslateY(-1.5);
        ch.setMaterial(matPhong(mullionColor, 0.4));
        ch.setMouseTransparent(true);

        // Tag + click handler so user can click the actual glass to open it.
        glass.setUserData(zoneId);
        glass.setCursor(Cursor.HAND);
        glass.setOnMousePressed(e -> {
            panel.activateSensor(zoneId);
            refreshAll();
            e.consume();
        });

        Translate slide = new Translate(cx, 0, cz);
        Group g = new Group(glass, cv, ch);
        g.getTransforms().add(slide);

        windowGroups.put(zoneId, g);
        windowSlides.put(zoneId, slide);
        world3D.getChildren().add(g);
    }

    private void addRoomLabel(String text, double x, double z) {
        // Bright label that sits flat on the floor. Lifted to negative Y
        // (which is UP in JavaFX) so it doesn't z-fight with the floor.
        Text t = new Text(text);
        t.setFont(Font.font("Arial Black", FontWeight.BLACK, 0.6));
        t.setFill(Color.web("#FFEFD0"));     // warm cream
        // Drop shadow for contrast against any floor color
        DropShadow ds = new DropShadow(0.15, 0.04, 0.04, Color.web("#000000", 0.7));
        t.setEffect(ds);

        // Rotate around the text's own centre so it lands centred at (x, z).
        // Text origin is at the BASELINE-LEFT corner of the first glyph.
        // After bounds computation, we shift the text so its visual centre
        // lands at the requested (x, z) after rotation.
        t.setTranslateY(-0.03);              // 3 cm above the floor
        // Use the layout bounds to centre the text on (x, z).
        // Width: approximately length * 0.32 chars wide at this font size.
        double approxW = text.length() * 0.33;
        double approxH = 0.5;
        t.setTranslateX(x - approxW / 2);
        t.setTranslateZ(z - approxH / 2);
        t.getTransforms().add(new Rotate(90, 0, 0, 0, Rotate.X_AXIS));
        t.setMouseTransparent(true);
        world3D.getChildren().add(t);
    }

    // ════════════════════════════════════════════════════════
    //  3D FURNITURE — simple low-poly props for visual depth
    // ════════════════════════════════════════════════════════
    private void buildFurniture() {
        // ── LIVING ROOM (X 0-4, Z 0-5) — warm modern lounge ─
        // L-shaped sofa: navy blue, anchored against west wall
        addBox( 1.0, 2.5, 0.9, 0.45, 1.8, "#3A5A7E");  // sofa base
        addBox( 0.55,2.5, 0.25,0.85, 1.8, "#2A4768");  // sofa back
        // Light wood coffee table
        addBox( 2.0, 2.5, 0.9, 0.35, 0.55,"#C9A878");

        // ── KITCHEN (X 10-14, Z 0-5) — bright modern kitchen ─
        // White counter along north wall
        addBox(12.0, 0.9, 3.6, 0.9, 0.6, "#F8F4EE");
        // White island in middle
        addBox(12.0, 2.8, 2.6, 0.9, 0.7, "#FFFFFF");
        // Dark stone sink inset
        addBox(12.0, 2.8, 0.5, 0.04, 0.35,"#3A3F4A");
        // Black bar stools
        addBox(11.0, 3.5, 0.35,0.5, 0.35,"#1F2228");
        addBox(13.0, 3.5, 0.35,0.5, 0.35,"#1F2228");

        // ── ENTRY (X 4-10, Z 0-5) ───────────────────────────
        // Modern console: pale oak
        addBox( 6.0, 0.5, 1.2, 0.8, 0.35,"#D0B58A");

        // ── MASTER BEDROOM (X 0-4, Z 5-10) ──────────────────
        // King bed centered, head against south wall
        addBox( 2.0, 7.8, 1.7, 0.45, 1.9, "#9A6E48");  // frame
        addBox( 2.0, 7.8, 1.55,0.20, 1.75,"#FFFFFF");  // mattress
        addBox( 1.4, 7.0, 0.5, 0.06, 0.6, "#E8E8F0");  // pillow L
        addBox( 2.6, 7.0, 0.5, 0.06, 0.6, "#E8E8F0");  // pillow R
        // Nightstand
        addBox( 0.5, 6.5, 0.5, 0.5, 0.5, "#B89878");
        // Dresser along north wall — lighter so it reads as furniture
        addBox( 2.5, 9.6, 1.6, 0.8, 0.45,"#A8B2BE");

        // ── BATHROOM (X 4-10, Z 5-10) ───────────────────────
        // Toilet
        addBox( 5.0, 7.5, 0.4, 0.55, 0.55,"#FFFFFF");
        addBox( 5.0, 7.85,0.42,0.4,  0.15,"#FFFFFF");  // tank
        // Sink + counter
        addBox( 5.0, 9.4, 1.0, 0.85, 0.45,"#E8DCC0");
        addBox( 5.0, 9.4, 0.4, 0.04, 0.3, "#8090A0");  // basin
        // Bathtub
        addBox( 8.5, 9.4, 1.4, 0.45, 0.7, "#FAFAF7");

        // ── BEDROOM 2 (X 10-14, Z 5-10) ─────────────────────
        // Single bed
        addBox(11.0, 7.5, 1.0, 0.4, 1.85,"#9A6E48");
        addBox(11.0, 7.5, 0.9, 0.18, 1.7, "#FFFFFF");
        addBox(11.0, 6.7, 0.4, 0.06, 0.55,"#E8E8F0");
        // Desk
        addBox(13.0, 6.5, 1.4, 0.75, 0.5, "#9A8978");
        // Wardrobe — light grey-blue so it doesn't read as a brown blob from above
        addBox(13.4, 9.4, 1.0, 1.8, 0.5, "#A8B2BE");

        // ── GARAGE (X 14-17.5, Z 3-8) — small car ───────────
        addBox(15.75, 5.5, 1.5, 0.4, 3.2, "#A82E3A");  // body
        addBox(15.75, 5.5, 1.25,0.35, 1.8, "#8B1E2E"); // cabin
        // wheels
        addBox(15.1, 4.4, 0.28,0.28, 0.45,"#1A1A1A");
        addBox(16.4, 4.4, 0.28,0.28, 0.45,"#1A1A1A");
        addBox(15.1, 6.6, 0.28,0.28, 0.45,"#1A1A1A");
        addBox(16.4, 6.6, 0.28,0.28, 0.45,"#1A1A1A");
    }

    /** Generic box at floor centre (cx,cz) sized w×h×d, sitting on floor. */
    private void addBox(double cx, double cz, double w, double h, double d, String hex) {
        Box b = new Box(w, h, d);
        b.setTranslateX(cx);
        b.setTranslateY(-h / 2);
        b.setTranslateZ(cz);
        b.setMaterial(matPhong(Color.web(hex), 0.1));
        b.setMouseTransparent(true);   // furniture is decorative — don't intercept clicks
        world3D.getChildren().add(b);
    }

    // ════════════════════════════════════════════════════════
    //  3D LIGHTING — ambient + key + warm rim
    // ════════════════════════════════════════════════════════
    private void buildLights() {
        // Bright soft ambient — does most of the lighting work. By making
        // ambient strong and PointLights weak, we get even, shadowless
        // illumination across the whole house without bright "sunshine"
        // patches on any particular spot of the floor.
        AmbientLight ambient = new AmbientLight(Color.web("#D8D2C2"));
        world3D.getChildren().add(ambient);

        // Subtle directional fill from above — adds just enough variation
        // that materials show their highlights, but never bright enough to
        // create a visible hot spot on the floor.
        PointLight top = new PointLight(Color.web("#FFFFFF", 0.25));
        top.setTranslateX(7);
        top.setTranslateY(-30);
        top.setTranslateZ(5);
        world3D.getChildren().add(top);
    }

    // ════════════════════════════════════════════════════════
    //  3D SENSOR MARKERS — one per device
    // ════════════════════════════════════════════════════════
    private void buildSensorMarkers() {
        for (Sensor s : panel.getSensors()) {
            Sensor3DMarker m = new Sensor3DMarker(s);
            markers.put(s.getZoneId(), m);
            world3D.getChildren().addAll(m.allNodes());
        }
    }

    // ════════════════════════════════════════════════════════
    //  SMOKE PALETTE — drag source for the user to release real
    //  smoke clouds into a room. On drop the cloud animates and
    //  triggers the nearest smoke detector.
    // ════════════════════════════════════════════════════════
    private VBox buildSmokePalette() {
        VBox v = new VBox(6);
        v.setPadding(new Insets(10, 12, 10, 12));
        v.setStyle("-fx-background-color:" + C_PANEL + "EE;"
                + "-fx-border-color:" + C_BORDER_HI + ";-fx-border-width:1;");

        Label title = label("SMOKE TEST", "hud-title");
        Label hint  = label("Drag into a room", "hud-sub");

        // The drag tile — a stylised smoke icon with a soft glow
        StackPane tile = new StackPane();
        tile.setPrefSize(80, 80);
        tile.setStyle("-fx-background-color:" + C_PANEL_2 + ";"
                + "-fx-border-color:" + C_RED + "AA;-fx-border-width:1;"
                + "-fx-cursor: hand;");

        // Three overlapping circles that read as a smoke puff
        Circle puff1 = new Circle(18, Color.web("#7C7C82", 0.85));
        Circle puff2 = new Circle(14, Color.web("#9A9AA0", 0.85));
        Circle puff3 = new Circle(11, Color.web("#B0B0B6", 0.85));
        puff1.setTranslateX(-10); puff1.setTranslateY(4);
        puff2.setTranslateX( 12); puff2.setTranslateY(-2);
        puff3.setTranslateX(  2); puff3.setTranslateY(-12);
        DropShadow glow = new DropShadow(10, Color.web(C_RED, 0.45));
        puff1.setEffect(glow);

        Label flame = new Label("🔥");
        flame.setStyle("-fx-font-size:18; -fx-text-fill:" + C_AMBER + ";");
        flame.setTranslateY(22);

        tile.getChildren().addAll(puff1, puff2, puff3, flame);

        // Drag-source handling. Set a string payload so the drop target
        // can verify it's a smoke drag (and not something else).
        tile.setOnDragDetected(e -> {
            javafx.scene.input.Dragboard db = tile.startDragAndDrop(
                    javafx.scene.input.TransferMode.COPY);
            javafx.scene.input.ClipboardContent cc =
                    new javafx.scene.input.ClipboardContent();
            cc.putString("smoke");
            db.setContent(cc);
            // Use a snapshot of the tile as the drag image
            db.setDragView(tile.snapshot(null, null), 40, 40);
            e.consume();
        });

        // Hover feedback
        tile.setOnMouseEntered(e -> tile.setStyle(
                "-fx-background-color:" + C_PANEL_2 + ";"
                        + "-fx-border-color:" + C_RED + ";-fx-border-width:2;"
                        + "-fx-cursor: hand;"));
        tile.setOnMouseExited(e -> tile.setStyle(
                "-fx-background-color:" + C_PANEL_2 + ";"
                        + "-fx-border-color:" + C_RED + "AA;-fx-border-width:1;"
                        + "-fx-cursor: hand;"));

        v.getChildren().addAll(title, tile, hint);
        v.setAlignment(Pos.CENTER);
        v.setMaxWidth(Region.USE_PREF_SIZE);
        return v;
    }

    /**
     * Release a smoke cloud at world coordinate (x, z). The cloud is a
     * group of semi-transparent grey spheres that:
     *   1. Drift upward slowly (animating their Y toward the ceiling)
     *   2. Scale up as they rise (dispersing)
     *   3. Fade out and remove themselves from the scene
     * After ~1.5 s the nearest in-room smoke detector fires.
     */
    private void releaseSmokeAt(double x, double z) {
        // Clamp drop point inside the house footprint to avoid releasing
        // smoke off the edge of the world.
        x = clamp(x, 0.5, 17.0);
        z = clamp(z, 0.5,  9.5);

        // Build a 5-puff cloud at floor level
        Group cloud = new Group();
        cloud.setMouseTransparent(true);
        Sphere[] puffs = new Sphere[5];
        double[][] offsets = {
                { 0.00, -0.10,  0.00 },
                { 0.35, -0.05, -0.25 },
                {-0.30, -0.15,  0.20 },
                { 0.20, -0.20,  0.30 },
                {-0.25, -0.08, -0.20 }
        };
        for (int i = 0; i < puffs.length; i++) {
            Sphere s = new Sphere(0.35);
            s.setTranslateX(x + offsets[i][0]);
            s.setTranslateY(offsets[i][1]);
            s.setTranslateZ(z + offsets[i][2]);
            PhongMaterial m = new PhongMaterial();
            m.setDiffuseColor(Color.web("#8E8E92", 0.55));
            m.setSpecularColor(Color.TRANSPARENT);
            s.setMaterial(m);
            puffs[i] = s;
        }
        cloud.getChildren().addAll(puffs);
        world3D.getChildren().add(cloud);

        // Log the user action
        panel.log(AlarmSystem.Severity.WARN, null,
                String.format("USER: smoke released at (%.1f, %.1f)", x, z));

        // Animate: rise + grow + fade
        Timeline rise = new Timeline();
        for (Sphere s : puffs) {
            double startY = s.getTranslateY();
            rise.getKeyFrames().addAll(
                    new KeyFrame(Duration.ZERO,
                            new KeyValue(s.translateYProperty(), startY),
                            new KeyValue(s.scaleXProperty(), 0.5),
                            new KeyValue(s.scaleYProperty(), 0.5),
                            new KeyValue(s.scaleZProperty(), 0.5),
                            new KeyValue(s.opacityProperty(), 0.0)),
                    new KeyFrame(Duration.millis(400),
                            new KeyValue(s.opacityProperty(), 1.0)),
                    new KeyFrame(Duration.millis(4000),
                            new KeyValue(s.translateYProperty(), -2.30, Interpolator.EASE_OUT),
                            new KeyValue(s.scaleXProperty(),     2.4,    Interpolator.EASE_OUT),
                            new KeyValue(s.scaleYProperty(),     2.4,    Interpolator.EASE_OUT),
                            new KeyValue(s.scaleZProperty(),     2.4,    Interpolator.EASE_OUT),
                            new KeyValue(s.opacityProperty(),    0.0,    Interpolator.EASE_OUT)));
        }
        rise.setOnFinished(e -> world3D.getChildren().remove(cloud));
        rise.play();

        // After 1.5 s, trigger the nearest smoke detector in the same room
        Sensor nearest = findNearestSmokeSensor(x, z);
        if (nearest != null) {
            PauseTransition delay = new PauseTransition(Duration.millis(1500));
            final Sensor target = nearest;
            delay.setOnFinished(e -> {
                if (!target.isActive()) {
                    panel.activateSensor(target.getZoneId());
                    refreshAll();
                }
            });
            delay.play();
        }
    }

    /** Returns the smoke sensor whose XZ position is closest to (x, z). */
    private Sensor findNearestSmokeSensor(double x, double z) {
        Sensor best = null;
        double bestDist = Double.MAX_VALUE;
        for (Sensor s : panel.getSensors()) {
            if (s.getDeviceType() != Sensor.DeviceType.SMOKE) continue;
            double dx = s.getPosition().x - x;
            double dz = s.getPosition().z - z;
            double d2 = dx * dx + dz * dz;
            if (d2 < bestDist) { bestDist = d2; best = s; }
        }
        return best;
    }

    private void animateCamera(double targetY, double targetX, double targetZ) {
        Timeline tl = new Timeline(new KeyFrame(Duration.millis(500),
                new KeyValue(camRotY.angleProperty(), targetY, Interpolator.EASE_BOTH),
                new KeyValue(camRotX.angleProperty(), targetX, Interpolator.EASE_BOTH),
                new KeyValue(camDolly.zProperty(),    targetZ, Interpolator.EASE_BOTH)));
        tl.play();
    }

    // ────────── material helpers ──────────
    private PhongMaterial matSolid(String hex, double specular) {
        return matPhong(Color.web(hex), specular);
    }
    private PhongMaterial matPhong(Color c, double specularStrength) {
        PhongMaterial m = new PhongMaterial();
        m.setDiffuseColor(c);
        if (specularStrength > 0) {
            m.setSpecularColor(c.deriveColor(0, 1, 1.6, specularStrength));
            m.setSpecularPower(40);
        } else {
            m.setSpecularColor(Color.TRANSPARENT);
        }
        return m;
    }

    // ════════════════════════════════════════════════════════
    //  RIGHT — CONTROL PANEL  (arm modes / keypad / system)
    // ════════════════════════════════════════════════════════
    private Node buildControlPanel() {
        VBox box = new VBox(0);
        box.setPrefWidth(330);
        box.setMinWidth(320);
        box.setStyle("-fx-background-color:" + C_PANEL + ";"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:0 0 0 1;");

        // ── ARM MODE section ────────────────────────────────
        VBox armBody = sectionBox(box, "ARM MODE", null);


        // ── PIN keypad ───────────────────────────────────────
        VBox pinBody = sectionBox(box, "AUTHORISATION", null );

        pinDisplayLabel = new Label("");
        pinDisplayLabel.setMaxWidth(Double.MAX_VALUE);
        pinDisplayLabel.setAlignment(Pos.CENTER);
        pinDisplayLabel.setStyle("-fx-text-fill:" + C_CYAN + ";"
                + "-fx-background-color:#06101F;"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:1;-fx-padding:11 0 11 0;"
                + "-fx-font-family:'Consolas','Courier New';"
                + "-fx-font-size:24;-fx-font-weight:bold;-fx-letter-spacing:8px;");
        applyGlow(pinDisplayLabel, FX_CYAN, 6);
        pinBody.getChildren().add(pinDisplayLabel);

        GridPane keypad = new GridPane();
        keypad.setHgap(5);
        keypad.setVgap(5);
        String[][] keys = {{"1","2","3"},{"4","5","6"},{"7","8","9"},{"CLR","0","OK"}};
        for (int r = 0; r < keys.length; r++)
            for (int c = 0; c < keys[r].length; c++)
                keypad.add(buildKeypadKey(keys[r][c]), c, r);
        pinBody.getChildren().add(keypad);

        HBox actions = new HBox(6);
        actions.getChildren().addAll(
                actionBtn("ARM",     C_RED,   () -> doArm()),
                actionBtn("DISARM",  C_GREEN, () -> doDisarm()),
                actionBtn("SILENCE", C_AMBER, () -> doSilence()));
        pinBody.getChildren().add(actions);



        // ── SYSTEM actions ──────────────────────────────────
        VBox sysBody = sectionBox(box, "SYSTEM", null);
        sysBody.getChildren().addAll(
                sysBtn("Reset Tripped Sensors",  C_AMBER, this::doResetSensors),
                sysBtn("Change Master PIN",      C_CYAN,  this::doChangePin),
                sysBtn("Camera : Isometric View",C_DIM,   () -> animateCamera(30, -35, -28)));

        VBox spacer = new VBox();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        box.getChildren().add(spacer);
        return box;
    }

    /**
     * Adds a styled section (header + body) into {@code parent} and returns
     * the inner body VBox so callers can populate it directly. This avoids
     * subclassing VBox and overriding getChildren() (which breaks layout).
     */
    private VBox sectionBox(Pane parent, String title, String sub) {
        HBox hdr = new HBox(8);
        hdr.setPadding(new Insets(11, 14, 11, 14));
        hdr.setAlignment(Pos.CENTER_LEFT);
        hdr.setStyle("-fx-background-color:" + C_PANEL_2 + ";"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:0 0 1 0;");
        hdr.getChildren().add(label(title, "panel-title"));
        Region sp = new Region(); HBox.setHgrow(sp, Priority.ALWAYS);
        hdr.getChildren().add(sp);
        if (sub != null) hdr.getChildren().add(label(sub, "panel-sub"));

        VBox body = new VBox(7);
        body.setPadding(new Insets(11, 14, 14, 14));

        VBox wrapper = new VBox(0, hdr, body);
        parent.getChildren().add(wrapper);
        return body;
    }

    private Label armModeButton(AlarmSystem.ArmMode mode, String text, String desc, String color) {
        VBox content = new VBox(2);
        Label t = new Label(text);
        t.setStyle("-fx-text-fill:" + color + ";"
                + "-fx-font-family:'Consolas','Courier New';"
                + "-fx-font-size:13;-fx-font-weight:bold;");
        Label d = new Label(desc);
        d.setStyle("-fx-text-fill:" + C_DIM + ";"
                + "-fx-font-family:'Consolas','Courier New';-fx-font-size:9;");
        content.getChildren().addAll(t, d);

        Label wrapper = new Label();
        wrapper.setGraphic(content);
        wrapper.setMaxWidth(Double.MAX_VALUE);
        wrapper.setStyle(armBtnStyle(false, color));
        wrapper.setOnMouseClicked(e -> markPendingArmMode(mode));
        wrapper.getProperties().put("mode", mode);
        wrapper.getProperties().put("color", color);
        return wrapper;
    }

    private void markPendingArmMode(AlarmSystem.ArmMode mode) {
        this.pendingArmMode = mode;
        for (Label b : armModeButtons) {
            AlarmSystem.ArmMode m = (AlarmSystem.ArmMode) b.getProperties().get("mode");
            String c              = (String) b.getProperties().get("color");
            b.setStyle(armBtnStyle(m == mode, c));
        }
    }

    private String armBtnStyle(boolean selected, String color) {
        return "-fx-background-color:" + (selected ? color + "22" : C_PANEL_2) + ";"
                + "-fx-border-color:" + (selected ? color : C_BORDER) + ";"
                + "-fx-border-width:" + (selected ? 2 : 1) + ";"
                + "-fx-padding:8 12 8 12;-fx-cursor:hand;";
    }

    private Label buildKeypadKey(String key) {
        String fg = key.equals("CLR") ? C_RED
                : key.equals("OK")  ? C_GREEN
                  : C_CYAN;
        Label l = new Label(key);
        l.setMinSize(80, 38);
        l.setMaxSize(Double.MAX_VALUE, 38);
        l.setAlignment(Pos.CENTER);
        l.setStyle(keypadKeyStyle(fg, false));
        l.setOnMousePressed(e  -> l.setStyle(keypadKeyStyle(fg, true)));
        l.setOnMouseReleased(e -> { l.setStyle(keypadKeyStyle(fg, false)); handleKeypad(key); });
        GridPane.setHgrow(l, Priority.ALWAYS);
        GridPane.setFillWidth(l, true);
        return l;
    }
    private String keypadKeyStyle(String fg, boolean pressed) {
        return "-fx-text-fill:" + fg + ";"
                + "-fx-background-color:" + (pressed ? fg + "22" : C_PANEL_2) + ";"
                + "-fx-border-color:" + (pressed ? fg : C_BORDER) + ";"
                + "-fx-border-width:1;"
                + "-fx-font-family:'Consolas','Courier New';"
                + "-fx-font-size:14;-fx-font-weight:bold;-fx-cursor:hand;";
    }

    private void handleKeypad(String key) {
        if (key.equals("CLR")) {
            pinBuf.setLength(0);
        } else if (key.equals("OK")) {
            switch (panel.getState()) {
                case ALARM:                                doSilence(); break;
                case ARMED: case EXIT_DELAY: case ENTRY_DELAY: doDisarm(); break;
                default:                                   doArm();     break;
            }
            return;
        } else if (pinBuf.length() < 8) {
            pinBuf.append(key);
        }
        pinDisplayLabel.setText("●".repeat(pinBuf.length()));
    }

    private Label actionBtn(String txt, String color, Runnable r) {
        Label l = new Label(txt);
        l.setMaxWidth(Double.MAX_VALUE);
        l.setAlignment(Pos.CENTER);
        l.setStyle("-fx-text-fill:" + color + ";"
                + "-fx-background-color:" + C_PANEL_2 + ";"
                + "-fx-border-color:" + color + "77;"
                + "-fx-border-width:1;-fx-padding:9 0 9 0;"
                + "-fx-font-family:'Consolas','Courier New';"
                + "-fx-font-size:11;-fx-font-weight:bold;-fx-cursor:hand;");
        HBox.setHgrow(l, Priority.ALWAYS);
        l.setOnMouseClicked(e -> r.run());
        return l;
    }

    private Label sysBtn(String txt, String color, Runnable r) {
        Label l = new Label(txt);
        l.setMaxWidth(Double.MAX_VALUE);
        l.setAlignment(Pos.CENTER_LEFT);
        l.setStyle("-fx-text-fill:" + color + ";"
                + "-fx-background-color:" + C_PANEL_2 + ";"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:1;-fx-padding:7 12 7 12;"
                + "-fx-font-family:'Consolas','Courier New';"
                + "-fx-font-size:10;-fx-cursor:hand;");
        l.setOnMouseClicked(e -> r.run());
        return l;
    }

    // ════════════════════════════════════════════════════════
    //  BOTTOM — EVENT LOG
    // ════════════════════════════════════════════════════════
    private Node buildEventLog() {
        VBox box = new VBox(0);
        box.setPrefHeight(160);
        box.setMinHeight(110);
        box.setStyle("-fx-background-color:" + C_PANEL + ";"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:1 0 0 0;");

        HBox hdr = new HBox(10);
        hdr.setPadding(new Insets(8, 14, 8, 14));
        hdr.setAlignment(Pos.CENTER_LEFT);
        hdr.setStyle("-fx-background-color:" + C_PANEL_2 + ";"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:0 0 1 0;");
        hdr.getChildren().add(label("EVENT LOG", "panel-title"));
        Region sp = new Region(); HBox.setHgrow(sp, Priority.ALWAYS);

        Label clearBtn = new Label("CLEAR");
        clearBtn.setStyle("-fx-text-fill:" + C_DIM + ";"
                + "-fx-background-color:" + C_PANEL + ";"
                + "-fx-border-color:" + C_BORDER + ";"
                + "-fx-border-width:1;-fx-padding:3 10 3 10;"
                + "-fx-font-family:'Consolas','Courier New';"
                + "-fx-font-size:10;-fx-cursor:hand;");
        clearBtn.setOnMouseClicked(e -> { panel.clearLog(); refreshLog(); });
        hdr.getChildren().addAll(sp, clearBtn);

        eventFlow = new TextFlow();
        eventFlow.setPadding(new Insets(8, 14, 8, 14));
        eventFlow.setStyle("-fx-background-color:" + C_PANEL + ";");

        eventScroll = new ScrollPane(eventFlow);
        eventScroll.setFitToWidth(true);
        eventScroll.setStyle("-fx-background:" + C_PANEL + ";"
                + "-fx-background-color:" + C_PANEL + ";"
                + "-fx-border-color:transparent;");
        VBox.setVgrow(eventScroll, Priority.ALWAYS);

        box.getChildren().addAll(hdr, eventScroll);
        return box;
    }

    // ════════════════════════════════════════════════════════
    //  ACTION HANDLERS
    // ════════════════════════════════════════════════════════
    private void doArm() {
        String pin = consumePin();
        if (pin.isEmpty()) { toast("Enter PIN on keypad first"); return; }
        if (!panel.arm(pendingArmMode, pin)) toast("ARM denied");
    }
    private void doDisarm() {
        String pin = consumePin();
        if (pin.isEmpty()) { toast("Enter PIN on keypad first"); return; }
        if (!panel.disarm(pin)) toast("DISARM denied — invalid PIN");
        else stopAlarmFlash();
    }
    private void doSilence() {
        String pin = consumePin();
        if (pin.isEmpty()) { toast("Enter PIN on keypad first"); return; }
        if (!panel.disarm(pin)) toast("SILENCE denied — invalid PIN");
        else stopAlarmFlash();
    }

    /**
     * Reset all tripped sensors — PIN-protected. Pops a dialog asking for
     * a valid user PIN; if the PIN is missing or invalid, the reset is
     * refused and a warning is shown. This prevents anyone from silently
     * clearing trip records on the panel.
     */
    private void doResetSensors() {
        TextInputDialog d = new TextInputDialog();
        d.setTitle("Reset Tripped Sensors");
        d.setHeaderText("Enter PIN to reset alarm sensors");
        d.setContentText("PIN:");
        styleDialog(d);
        Optional<String> entered = d.showAndWait();
        if (entered.isEmpty()) return;             // user cancelled

        AlarmSystem.UserCode user = panel.validatePin(entered.get());
        if (user == null) {
            // Wrong / unknown PIN — refuse and log
            panel.log(AlarmSystem.Severity.WARN, null,
                    "Reset DENIED — invalid PIN");
            Alert a = new Alert(Alert.AlertType.WARNING);
            a.setTitle("Reset failed");
            a.setHeaderText(null);
            a.setContentText("Incorrect PIN. Sensors were NOT reset.");
            styleDialog(a);
            a.showAndWait();
            refreshAll();
            return;
        }

        // PIN OK → perform the reset
        panel.resetAllSensors();
        panel.log(AlarmSystem.Severity.INFO, null,
                "Sensors reset by " + user.name);
        refreshAll();
    }

    private void doChangePin() {
        TextInputDialog d1 = new TextInputDialog();
        d1.setTitle("Change PIN");
        d1.setHeaderText("Enter current Master PIN");
        d1.setContentText("Current PIN:");
        styleDialog(d1);
        Optional<String> oldP = d1.showAndWait();
        if (oldP.isEmpty()) return;

        TextInputDialog d2 = new TextInputDialog();
        d2.setTitle("Change PIN");
        d2.setHeaderText("Enter new PIN (4-8 digits)");
        d2.setContentText("New PIN:");
        styleDialog(d2);
        Optional<String> newP = d2.showAndWait();
        if (newP.isEmpty()) return;

        boolean ok = panel.changePin(oldP.get(), newP.get());
        Alert a = new Alert(ok ? Alert.AlertType.INFORMATION : Alert.AlertType.WARNING);
        a.setTitle(ok ? "PIN changed" : "Change failed");
        a.setHeaderText(null);
        a.setContentText(ok ? "Master PIN updated successfully."
                : "Failed — verify current PIN and that new PIN is at least 4 digits.");
        styleDialog(a);
        a.showAndWait();
    }

    private String consumePin() {
        String p = pinBuf.toString();
        pinBuf.setLength(0);
        pinDisplayLabel.setText("");
        return p;
    }

    private void toast(String msg) { panel.log(AlarmSystem.Severity.WARN, null, "UI: " + msg); }

    // ════════════════════════════════════════════════════════
    //  PanelListener implementation
    // ════════════════════════════════════════════════════════
    @Override
    public void onStateChanged(AlarmSystem.AlarmState s, AlarmSystem.ArmMode mode) {
        Platform.runLater(() -> {
            String txt; String col; String bg;
            switch (s) {
                case READY:        txt = "● READY";              col = C_GREEN; bg = C_PANEL;   break;
                case NOT_READY:    txt = "◌ NOT READY";          col = C_AMBER; bg = C_PANEL;   break;
                case EXIT_DELAY:   txt = "→ EXIT DELAY";          col = C_AMBER; bg = "#1A1300"; break;
                case ARMED:        txt = "■ ARMED — " + mode;    col = C_AMBER; bg = "#1A1300"; break;
                case ENTRY_DELAY:  txt = "← ENTRY DELAY";         col = C_RED;   bg = "#1A0000"; break;
                case ALARM:        txt = "!!! ALARM ACTIVE !!!"; col = C_RED;   bg = "#1A0000"; break;
                default:           txt = s.name(); col = C_TEXT; bg = C_PANEL;
            }
            statusBigLabel.setText(txt);
            statusBigLabel.setTextFill(Color.web(col));
            applyGlow(statusBigLabel, Color.web(col), s == AlarmSystem.AlarmState.ALARM ? 18 : 8);
            modeLabel.setText("MODE: " + mode);
            modeLabel.setTextFill(Color.web(col));
            statusBar.setStyle("-fx-background-color:" + bg + ";"
                    + "-fx-border-color:" + C_BORDER + ";"
                    + "-fx-border-width:0 0 1 0;");

            if (s == AlarmSystem.AlarmState.ALARM) startAlarmFlash();
            else                                   stopAlarmFlash();
            if (s != AlarmSystem.AlarmState.ENTRY_DELAY && s != AlarmSystem.AlarmState.EXIT_DELAY)
                countdownLabel.setVisible(false);

            updateFloorTint(s);
            refreshZoneRows();
        });
    }

    @Override public void onSensorActivated(Sensor s) { Platform.runLater(this::refreshZoneRows); }
    @Override public void onAlarmTriggered(Sensor s) {
        Sensor3DMarker m = markers.get(s.getZoneId());
        if (m != null) m.flashAlarm();
    }
    @Override
    public void onCountdownTick(int secondsLeft, boolean isExitDelay) {
        Platform.runLater(() -> {
            countdownLabel.setVisible(true);
            countdownLabel.setText((isExitDelay ? "EXIT IN " : "ENTRY IN ") + secondsLeft + "s");
            countdownLabel.setTextFill(Color.web(isExitDelay ? C_AMBER : C_RED));
        });
    }
    @Override public void onLogUpdated() { Platform.runLater(this::refreshLog); }

    // ── Refreshers ──────────────────────────────────────────
    private void refreshAll() { refreshZoneRows(); refreshLog(); }

    private void refreshZoneRows() {
        for (ZoneRow zr : zoneRowMap.values()) zr.refresh();
        for (Sensor3DMarker m : markers.values()) m.refresh();
    }

    private void refreshLog() {
        eventFlow.getChildren().clear();
        List<AlarmSystem.Event> events = panel.getEvents();
        int start = Math.max(0, events.size() - 60);
        for (int i = start; i < events.size(); i++) {
            AlarmSystem.Event e = events.get(i);
            Color c;
            switch (e.severity) {
                case ALARM:   c = FX_RED;                   break;
                case FIRE:    c = Color.web("#FF6B3D");     break;
                case WARN:    c = Color.web("#FFD069");     break;
                case CONTROL: c = Color.web("#7FCFFF");     break;
                default:      c = Color.web(C_DIM);
            }
            Text t = new Text(e.formatted() + "\n");
            t.setFill(c);
            t.setFont(Font.font("Consolas", 10.5));
            eventFlow.getChildren().add(t);
        }
        Platform.runLater(() -> eventScroll.setVvalue(1.0));
    }

    private void startClock() {
        clockTL = new Timeline(new KeyFrame(Duration.seconds(1), e ->
                clockLabel.setText(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")))));
        clockTL.setCycleCount(Animation.INDEFINITE);
        clockTL.play();
    }

    private void startAlarmFlash() {
        if (alarmFlashTL != null && alarmFlashTL.getStatus() == Animation.Status.RUNNING) return;
        alarmFlashTL = new Timeline(new KeyFrame(Duration.millis(450), e -> {
            flashState = !flashState;
            statusBar.setStyle("-fx-background-color:" + (flashState ? "#3A0000" : "#1A0000") + ";"
                    + "-fx-border-color:" + C_RED + ";-fx-border-width:0 0 1 0;");
        }));
        alarmFlashTL.setCycleCount(Animation.INDEFINITE);
        alarmFlashTL.play();
    }
    private void stopAlarmFlash() { if (alarmFlashTL != null) alarmFlashTL.stop(); flashState = false; }

    private void updateFloorTint(AlarmSystem.AlarmState s) {
        if (floorBox == null) return;
        PhongMaterial m = (PhongMaterial) floorBox.getMaterial();
        switch (s) {
            case ARMED: m.setDiffuseColor(M_FLOOR.deriveColor(0, 1, 0.90, 1)); break;
            case ALARM: m.setDiffuseColor(Color.web("#D8806E"));               break;
            default:    m.setDiffuseColor(M_FLOOR);
        }
    }
    // ════════════════════════════════════════════════════════
    //  ZONE ROW — left-panel device list
    // ════════════════════════════════════════════════════════
    private class ZoneRow {
        final Sensor s;
        final HBox   node;
        final Circle dot;
        final Label  zid, name, loc, type, status;

        ZoneRow(Sensor s) {
            this.s = s;
            node = new HBox(10);
            node.setPadding(new Insets(8, 12, 8, 12));
            node.setAlignment(Pos.CENTER_LEFT);
            node.setStyle(rowStyle(false));
            node.setOnMouseEntered(e -> node.setStyle(rowStyle(true)));
            node.setOnMouseExited (e -> node.setStyle(rowStyle(false)));
            node.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.SECONDARY) {
                    TextInputDialog d = new TextInputDialog();
                    d.setTitle("Bypass " + s.getZoneId());
                    d.setHeaderText("Toggle bypass for " + s.getName());
                    d.setContentText("Enter PIN:");
                    styleDialog(d);
                    d.showAndWait().ifPresent(p -> { panel.toggleBypass(s.getZoneId(), p); refreshAll(); });
                } else {
                    panel.activateSensor(s.getZoneId());
                    refreshAll();
                }
            });

            dot = new Circle(5);
            dot.setStrokeWidth(0);

            zid = new Label(s.getZoneId());
            zid.setStyle("-fx-text-fill:" + C_DIM + ";"
                    + "-fx-font-family:'Consolas','Courier New';-fx-font-size:9;");
            zid.setMinWidth(28);

            name = new Label(s.getName());
            name.setStyle("-fx-text-fill:" + C_TEXT + ";"
                    + "-fx-font-family:'Consolas','Courier New';"
                    + "-fx-font-size:11;-fx-font-weight:bold;");

            loc = new Label(s.getLocation());
            loc.setStyle("-fx-text-fill:" + C_DIM + ";"
                    + "-fx-font-family:'Consolas','Courier New';-fx-font-size:9;");

            VBox names = new VBox(1, name, loc);
            HBox.setHgrow(names, Priority.ALWAYS);
            names.setMaxWidth(Double.MAX_VALUE);

            type = new Label(s.getDeviceType().displayName.toUpperCase());
            type.setStyle("-fx-text-fill:" + s.getColorHex() + ";"
                    + "-fx-font-family:'Consolas','Courier New';"
                    + "-fx-font-size:9;-fx-font-weight:bold;");
            type.setMinWidth(58);

            status = new Label("");
            status.setStyle("-fx-font-family:'Consolas','Courier New';"
                    + "-fx-font-size:10;-fx-font-weight:bold;");
            status.setMinWidth(64);
            status.setAlignment(Pos.CENTER_RIGHT);

            node.getChildren().addAll(dot, zid, names, type, status);
            refresh();
        }

        void refresh() {
            String txt = s.getCurrentStatusText();
            Color  dotC, txtC;

            if (s.isBypassed())             { dotC = FX_DIM;   txtC = FX_DIM;   }
            else if (!s.isEnabled())        { dotC = FX_DIM;   txtC = FX_DIM;   }
            else if (s.isActive()) {
                if (s.getDeviceType() == Sensor.DeviceType.LIGHT)  { dotC = FX_AMBER; txtC = FX_AMBER; }
                else if (s.getDeviceType() == Sensor.DeviceType.AC){ dotC = Color.web(C_CYAN); txtC = Color.web(C_CYAN); }
                else if (s.getDeviceType() == Sensor.DeviceType.SMOKE){ dotC = FX_RED; txtC = FX_RED; }
                else                                                 { dotC = FX_RED;   txtC = FX_RED; }
            }
            else                             { dotC = FX_GREEN; txtC = FX_GREEN; }

            dot.setFill(dotC);
            dot.setEffect(new DropShadow(8, dotC));

            // Dim text when control device is OFF (so "OFF" reads as inactive)
            if (s.isControlDevice() && !s.isActive()) {
                name.setOpacity(0.55); loc.setOpacity(0.55); type.setOpacity(0.6);
            } else {
                name.setOpacity(1.0);  loc.setOpacity(1.0);  type.setOpacity(1.0);
            }

            status.setText(txt);
            status.setTextFill(txtC);
        }
        private String rowStyle(boolean hover) {
            return "-fx-background-color:" + (hover ? C_PANEL_2 : C_PANEL) + ";"
                    + "-fx-border-color:" + C_BORDER + ";-fx-border-width:0 0 1 0;-fx-cursor:hand;";
        }
    }

    // ════════════════════════════════════════════════════════
    //  3D SENSOR MARKER — DIFFERENT visual per device type
    //
    //  • LIGHT  — pendant cord + glowing bulb sphere + real PointLight
    //             (clicking toggles ON/OFF; emits warm light when ON)
    //  • AC     — wall-mounted box with vent + LED indicator
    //  • DOOR   — flat marker on door frame
    //  • WINDOW — round dot on window frame
    //  • SMOKE  — disc on ceiling with red LED
    // ════════════════════════════════════════════════════════
    private class Sensor3DMarker {
        final Sensor sensor;
        final List<Node> nodes = new ArrayList<>();

        // Common
        Node     primary;        // the clickable shape
        Tooltip  tooltip;

        // Light specific
        Sphere      bulbSphere;
        Sphere      bulbHalo;
        Cylinder    cord;
        PointLight  bulbLight;

        // AC specific
        Box         acBody;
        Sphere      acLed;

        // Door / Window specific
        Box         contactBox;
        Sphere      contactDot;

        // Smoke specific
        Cylinder    smokeDisc;
        Sphere      smokeLed;

        Sensor3DMarker(Sensor s) {
            this.sensor = s;
            Sensor.P3 p = s.getPosition();

            switch (s.getDeviceType()) {
                case LIGHT:  buildLight (p); break;
                case AC:     buildAC    (p); break;
                case DOOR:   buildDoor  (p); break;
                case WINDOW: buildWindow(p); break;
                case SMOKE:  buildSmoke (p); break;
            }

            tooltip = new Tooltip(s.getZoneId() + " · " + s.getName() + "\n" + s.getLocation());
            if (primary != null) {
                // Tag with zoneId so the camera knows NOT to orbit when
                // the user presses on this device.
                primary.setUserData(sensor.getZoneId());
                Tooltip.install(primary, tooltip);
                // Use MOUSE_PRESSED (not MOUSE_CLICKED) so even if the
                // user's hand jitters during press→release, the action
                // still fires. We consume the event so the wrap-level
                // event filter sees it was handled and doesn't orbit.
                primary.setOnMousePressed(e -> {
                    panel.activateSensor(sensor.getZoneId());
                    refreshAll();
                    e.consume();
                });
                primary.setCursor(Cursor.HAND);
                primary.setOnMouseEntered(e -> hover(true));
                primary.setOnMouseExited (e -> hover(false));
            }
        }

        // ── LIGHT BULB ──────────────────────────────────────
        private void buildLight(Sensor.P3 p) {
            // Cord from ceiling (-2.4) down to bulb (-2.05)
            cord = new Cylinder(0.012, 0.35);
            cord.setTranslateX(p.x);
            cord.setTranslateY(-2.225);   // mid-point between ceiling & bulb
            cord.setTranslateZ(p.z);
            cord.setMaterial(matSolid("#222226", 0));
            cord.setMouseTransparent(true);

            // Bulb (clickable)
            bulbSphere = new Sphere(0.13);
            bulbSphere.setTranslateX(p.x);
            bulbSphere.setTranslateY(p.y);
            bulbSphere.setTranslateZ(p.z);

            // Halo — semi-transparent bigger sphere shown only when ON
            bulbHalo = new Sphere(0.32);
            bulbHalo.setTranslateX(p.x);
            bulbHalo.setTranslateY(p.y);
            bulbHalo.setTranslateZ(p.z);
            PhongMaterial halo = new PhongMaterial();
            halo.setDiffuseColor(Color.web("#FFE7A0", 0.18));
            bulbHalo.setMaterial(halo);
            bulbHalo.setMouseTransparent(true);
            bulbHalo.setVisible(false);

            // Real point light — illuminates the room when bulb is ON
            bulbLight = new PointLight(M_BULB_ON);
            bulbLight.setTranslateX(p.x);
            bulbLight.setTranslateY(p.y);
            bulbLight.setTranslateZ(p.z);
            bulbLight.setLightOn(false);

            primary = bulbSphere;
            nodes.add(cord);
            nodes.add(bulbHalo);
            nodes.add(bulbSphere);
            nodes.add(bulbLight);
        }

        // ── AIR CONDITIONER ─────────────────────────────────
        private void buildAC(Sensor.P3 p) {
            // Body — wall-mounted box (wider in X, short in Y, shallow Z)
            // Face it depending on which wall it's on
            boolean onSouthWall = p.z < 1.5;          // not used here, all our ACs are on west/east
            boolean onWestWall  = p.x < 1.0;
            boolean onEastWall  = p.x > 13.0;

            double bw = onWestWall || onEastWall ? 0.18 : 0.9;
            double bd = onWestWall || onEastWall ? 0.9  : 0.18;
            acBody = new Box(bw, 0.32, bd);
            acBody.setTranslateX(p.x);
            acBody.setTranslateY(p.y);
            acBody.setTranslateZ(p.z);
            acBody.setMaterial(matPhong(M_AC_BODY, 0.15));

            // Slat lines (thin dark stripes) for realism
            for (int i = 0; i < 4; i++) {
                Box slat = new Box(bw * 0.92, 0.02, bd * 0.92);
                slat.setTranslateX(p.x);
                slat.setTranslateY(p.y - 0.1 + i * 0.06);
                slat.setTranslateZ(p.z);
                slat.setMaterial(matSolid("#1A1A1F", 0));
                slat.setMouseTransparent(true);
                nodes.add(slat);
            }

            // LED indicator (small sphere, blue when ON)
            acLed = new Sphere(0.035);
            double ledX = p.x + (onWestWall ? bw / 2 + 0.005 : onEastWall ? -bw / 2 - 0.005 : bw / 2 - 0.06);
            acLed.setTranslateX(ledX);
            acLed.setTranslateY(p.y + 0.10);
            acLed.setTranslateZ(p.z + (onWestWall || onEastWall ? bd / 2 - 0.06 : 0));
            acLed.setMaterial(matPhong(Color.web("#444"), 0));
            acLed.setMouseTransparent(true);

            primary = acBody;
            nodes.add(acBody);
            nodes.add(acLed);
        }

        // ── DOOR contact ────────────────────────────────────
        private void buildDoor(Sensor.P3 p) {
            contactBox = new Box(0.08, 0.18, 0.05);
            contactBox.setTranslateX(p.x + 0.45);
            contactBox.setTranslateY(p.y);
            contactBox.setTranslateZ(p.z);
            contactBox.setMaterial(matPhong(Color.web("#4FC3F7"), 0.4));

            primary = contactBox;
            nodes.add(contactBox);
        }

        // ── WINDOW contact ──────────────────────────────────
        private void buildWindow(Sensor.P3 p) {
            contactDot = new Sphere(0.07);
            contactDot.setTranslateX(p.x + 0.55);
            contactDot.setTranslateY(p.y - 0.4);
            contactDot.setTranslateZ(p.z);
            contactDot.setMaterial(matPhong(Color.web("#4FC3F7"), 0.5));

            primary = contactDot;
            nodes.add(contactDot);
        }

        // ── SMOKE detector ──────────────────────────────────
        private void buildSmoke(Sensor.P3 p) {
            smokeDisc = new Cylinder(0.18, 0.04);
            smokeDisc.setTranslateX(p.x);
            smokeDisc.setTranslateY(p.y);
            smokeDisc.setTranslateZ(p.z);
            smokeDisc.setMaterial(matPhong(M_SMOKE, 0.1));

            // Tiny LED in the centre
            smokeLed = new Sphere(0.025);
            smokeLed.setTranslateX(p.x);
            smokeLed.setTranslateY(p.y - 0.022);
            smokeLed.setTranslateZ(p.z);
            smokeLed.setMaterial(matPhong(Color.web("#666"), 0));
            smokeLed.setMouseTransparent(true);

            primary = smokeDisc;
            nodes.add(smokeDisc);
            nodes.add(smokeLed);
        }

        List<Node> allNodes() { return nodes; }

        // ── Visual refresh from sensor state ────────────────
        void refresh() {
            switch (sensor.getDeviceType()) {
                case LIGHT: {
                    boolean on = sensor.isActive();
                    PhongMaterial mat = new PhongMaterial();
                    if (on) {
                        mat.setDiffuseColor(M_BULB_ON);
                        mat.setSpecularColor(Color.WHITE);
                        mat.setSpecularPower(80);
                    } else {
                        mat.setDiffuseColor(M_BULB_OFF);
                        mat.setSpecularColor(Color.web("#222"));
                    }
                    bulbSphere.setMaterial(mat);
                    bulbHalo.setVisible(on);
                    bulbLight.setLightOn(on);
                    break;
                }
                case AC: {
                    boolean on = sensor.isActive();
                    PhongMaterial bodyMat = new PhongMaterial();
                    bodyMat.setDiffuseColor(on
                            ? M_AC_BODY.interpolate(M_AC_ON, 0.15)
                            : M_AC_BODY);
                    bodyMat.setSpecularColor(Color.web("#FFFFFF"));
                    bodyMat.setSpecularPower(50);
                    acBody.setMaterial(bodyMat);

                    PhongMaterial ledMat = new PhongMaterial();
                    ledMat.setDiffuseColor(on ? M_AC_ON : Color.web("#333"));
                    ledMat.setSpecularColor(on ? Color.web("#88DDFF") : Color.web("#222"));
                    acLed.setMaterial(ledMat);
                    break;
                }
                case DOOR: {
                    boolean open = sensor.isActive();
                    // Sensor contact box colour
                    PhongMaterial m = new PhongMaterial();
                    m.setDiffuseColor(open ? FX_RED : Color.web("#4FC3F7"));
                    m.setSpecularColor(Color.WHITE);
                    m.setSpecularPower(40);
                    contactBox.setMaterial(m);
                    // Physical animation — most doors swing on a hinge,
                    // but the garage door slides upward like a roll-up.
                    Rotate hinge = doorHinges.get(sensor.getZoneId());
                    Translate slide = windowSlides.get(sensor.getZoneId());
                    if (hinge != null) {
                        Timeline tl = new Timeline(new KeyFrame(Duration.millis(450),
                                new KeyValue(hinge.angleProperty(),
                                        open ? 85 : 0,
                                        Interpolator.EASE_BOTH)));
                        tl.play();
                    } else if (slide != null) {
                        // Roll-up: door slides upward into the wall when open.
                        Timeline tl = new Timeline(new KeyFrame(Duration.millis(700),
                                new KeyValue(slide.yProperty(),
                                        open ? -2.2 : 0,
                                        Interpolator.EASE_OUT)));
                        tl.play();
                    }
                    break;
                }
                case WINDOW: {
                    boolean open = sensor.isActive();
                    PhongMaterial m = new PhongMaterial();
                    m.setDiffuseColor(open ? FX_RED : Color.web("#4FC3F7"));
                    m.setSpecularColor(Color.WHITE);
                    m.setSpecularPower(60);
                    contactDot.setMaterial(m);
                    // Slide the glass upward to "open" (visible because the
                    // dark frame stays put while the inner glass moves up).
                    Translate slide = windowSlides.get(sensor.getZoneId());
                    if (slide != null) {
                        Timeline tl = new Timeline(new KeyFrame(Duration.millis(400),
                                new KeyValue(slide.yProperty(),
                                        open ? -0.8 : 0,
                                        Interpolator.EASE_BOTH)));
                        tl.play();
                    }
                    break;
                }
                case SMOKE: {
                    boolean fire = sensor.isActive();
                    PhongMaterial m = new PhongMaterial();
                    m.setDiffuseColor(fire ? FX_RED : M_SMOKE);
                    m.setSpecularColor(fire ? Color.web("#FF8888") : Color.web("#DDD"));
                    m.setSpecularPower(40);
                    smokeDisc.setMaterial(m);

                    PhongMaterial led = new PhongMaterial();
                    led.setDiffuseColor(fire ? Color.web("#FF3333") : Color.web("#666"));
                    smokeLed.setMaterial(led);
                    break;
                }
            }
        }

        void hover(boolean on) {
            double scale = on ? 1.25 : 1.0;
            if (primary instanceof Sphere) {
                ScaleTransition st = new ScaleTransition(Duration.millis(120), primary);
                st.setToX(scale); st.setToY(scale); st.setToZ(scale);
                st.play();
            } else if (primary instanceof Box) {
                ScaleTransition st = new ScaleTransition(Duration.millis(120), primary);
                st.setToX(scale); st.setToY(scale); st.setToZ(scale);
                st.play();
            } else if (primary instanceof Cylinder) {
                ScaleTransition st = new ScaleTransition(Duration.millis(120), primary);
                st.setToX(scale); st.setToY(1); st.setToZ(scale);
                st.play();
            }
        }

        void flashAlarm() {
            if (primary == null) return;
            ScaleTransition st = new ScaleTransition(Duration.millis(200), primary);
            st.setFromX(1); st.setFromY(1); st.setFromZ(1);
            st.setToX(2.4); st.setToY(2.4); st.setToZ(2.4);
            st.setAutoReverse(true);
            st.setCycleCount(6);
            st.play();
        }
    }

    // ════════════════════════════════════════════════════════
    //  STYLE HELPERS
    // ════════════════════════════════════════════════════════
    private Label label(String text, String cls) {
        Label l = new Label(text);
        l.setStyle(styleFor(cls));
        return l;
    }

    private String styleFor(String cls) {
        switch (cls) {
            case "title-brand":
                return "-fx-text-fill:" + C_CYAN + ";"
                        + "-fx-font-family:'Consolas','Courier New';"
                        + "-fx-font-size:15;-fx-font-weight:bold;-fx-letter-spacing:4px;";
            case "title-sub":
                return "-fx-text-fill:" + C_DIM + ";"
                        + "-fx-font-family:'Consolas','Courier New';"
                        + "-fx-font-size:9;-fx-letter-spacing:3px;";
            case "clock":
                return "-fx-text-fill:" + C_CYAN + ";"
                        + "-fx-font-family:'Consolas','Courier New';"
                        + "-fx-font-size:17;-fx-font-weight:bold;";
            case "status-big":
                return "-fx-text-fill:" + C_GREEN + ";"
                        + "-fx-font-family:'Consolas','Courier New';"
                        + "-fx-font-size:13;-fx-font-weight:bold;-fx-letter-spacing:2px;";
            case "status-mode":
                return "-fx-text-fill:" + C_TEXT + ";"
                        + "-fx-font-family:'Consolas','Courier New';"
                        + "-fx-font-size:11;-fx-letter-spacing:1px;";
            case "countdown":
                return "-fx-text-fill:" + C_AMBER + ";"
                        + "-fx-font-family:'Consolas','Courier New';"
                        + "-fx-font-size:11;-fx-font-weight:bold;";
            case "panel-title":
                return "-fx-text-fill:" + C_CYAN + ";"
                        + "-fx-font-family:'Consolas','Courier New';"
                        + "-fx-font-size:11;-fx-font-weight:bold;-fx-letter-spacing:3px;";
            case "panel-sub":
                return "-fx-text-fill:" + C_DIM + ";"
                        + "-fx-font-family:'Consolas','Courier New';"
                        + "-fx-font-size:9;-fx-letter-spacing:2px;";
            case "panel-hint":
                return "-fx-text-fill:" + C_DIM + ";"
                        + "-fx-font-family:'Consolas','Courier New';-fx-font-size:9;";
            case "hud-title":
                return "-fx-text-fill:" + C_CYAN + ";"
                        + "-fx-font-family:'Consolas','Courier New';"
                        + "-fx-font-size:10;-fx-font-weight:bold;-fx-letter-spacing:3px;";
            case "hud-sub":
                return "-fx-text-fill:" + C_DIM + ";"
                        + "-fx-font-family:'Consolas','Courier New';-fx-font-size:9;";
            default:
                return "-fx-text-fill:" + C_TEXT + ";-fx-font-family:'Consolas','Courier New';";
        }
    }

    private void applyGlow(Node n, Color c, double radius) {
        DropShadow ds = new DropShadow(radius, c);
        ds.setSpread(0.25);
        n.setEffect(ds);
    }

    private void styleDialog(Dialog<?> d) {
        DialogPane dp = d.getDialogPane();
        dp.setStyle("-fx-background-color:" + C_PANEL + ";");
        dp.lookupAll(".label").forEach(n -> n.setStyle("-fx-text-fill:" + C_TEXT + ";"));
    }

    /**
     * Writes a small CSS file once and links it on the scene. Keeps inline
     * setStyle() calls minimal for things like ScrollBars and TextFields.
     */
    private void attachStylesheet(Scene scene) {
        try {
            String css =
                    ".scroll-bar:vertical, .scroll-bar:horizontal {"
                            + "-fx-background-color: " + C_PANEL + ";}"
                            + ".scroll-bar .thumb { -fx-background-color: " + C_BORDER_HI + "; -fx-background-radius: 0;}"
                            + ".scroll-bar .track { -fx-background-color: " + C_PANEL + ";}"
                            + ".scroll-bar .increment-button, .scroll-bar .decrement-button { -fx-background-color: transparent; -fx-padding: 0;}"
                            + ".text-input { -fx-background-color: #06101F; -fx-text-fill: " + C_TEXT + "; -fx-prompt-text-fill: " + C_DIM + "; -fx-border-color: " + C_BORDER + "; -fx-font-family: 'Consolas','Courier New'; -fx-font-size: 12;}"
                            + ".dialog-pane { -fx-background-color: " + C_PANEL + "; }"
                            + ".dialog-pane .header-panel { -fx-background-color: " + C_PANEL_2 + "; }"
                            + ".dialog-pane .header-panel .label { -fx-text-fill: " + C_CYAN + "; -fx-font-family: 'Consolas','Courier New'; -fx-font-weight: bold; }"
                            + ".dialog-pane .content.label { -fx-text-fill: " + C_TEXT + "; -fx-font-family: 'Consolas','Courier New'; }"
                            + ".dialog-pane .button { -fx-background-color: " + C_PANEL_2 + "; -fx-text-fill: " + C_CYAN + "; -fx-border-color: " + C_BORDER + "; -fx-font-family: 'Consolas','Courier New'; }"
                            + ".dialog-pane .button:hover { -fx-background-color: " + C_BORDER_HI + "; }"
                            + ".tooltip { -fx-background-color: " + C_PANEL + "; -fx-text-fill: " + C_TEXT + "; -fx-border-color: " + C_BORDER_HI + "; -fx-border-width: 1; -fx-font-family: 'Consolas','Courier New'; -fx-font-size: 11;}";
            File tmp = File.createTempFile("securefx-", ".css");
            tmp.deleteOnExit();
            Files.writeString(tmp.toPath(), css);
            scene.getStylesheets().add(tmp.toURI().toString());
        } catch (Exception ignored) {}
    }

    // ════════════════════════════════════════════════════════
    //  MAIN
    // ════════════════════════════════════════════════════════
    public static void main(String[] args) {
        // GPU pipeline preference for JavaFX 3D
        System.setProperty("prism.forceGPU", "true");
        launch(args);
    }
}