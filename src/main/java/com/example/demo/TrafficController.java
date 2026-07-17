package com.example.demo;

import java.util.LinkedList;
import java.util.Queue;
import java.util.Random;
import java.util.Map;
import java.util.HashMap;

import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class TrafficController {

    private final double MU = 0.45;
    private final Random random = new Random();

    private double lambdaLeft;
    private double lambdaRight;
    private int thresholdLeft;
    private int thresholdRight;
    
    // Dynamic Simulation States
    private int leftQ = 0;
    private int rightQ = 0;
    private String currentGreen = "LEFT";
    private boolean isSwitching = false;
    private int switchDelayCounter = 0;
    private Queue<Integer> leftQueueArrivalTimes = new LinkedList<>();
    private Queue<Integer> rightQueueArrivalTimes = new LinkedList<>();
    private long dynamicTotalWait = 0;
    private int dynamicServedCount = 0;

    // Fixed-Time Simulation States (14s cycles)
    private int fixedLeftQ = 0;
    private int fixedRightQ = 0;
    private Queue<Integer> fixedLeftQueueArrivalTimes = new LinkedList<>();
    private Queue<Integer> fixedRightQueueArrivalTimes = new LinkedList<>();
    private long fixedTotalWait = 0;
    private int fixedServedCount = 0;

    private int tickCounter = 0;
    private boolean isFinished = false;
    private String lastServedLog = "None";

    @GetMapping("/start")
    public Map<String, Object> startSimulation(@RequestParam double lLeft, @RequestParam double lRight) {
        this.lambdaLeft = Math.min(Math.max(0.01, lLeft), MU - 0.01);
        this.lambdaRight = Math.min(Math.max(0.01, lRight), MU - 0.01);

        double lqLeft = (lambdaLeft * lambdaLeft) / (MU * (MU - lambdaLeft));
        double lqRight = (lambdaRight * lambdaRight) / (MU * (MU - lambdaRight));

        thresholdLeft = Math.max(2, (int) Math.round(2 * lqLeft));
        thresholdRight = Math.max(2, (int) Math.round(2 * lqRight));

        // Reset Dynamic States
        leftQ = 0;
        rightQ = 0;
        currentGreen = "LEFT";
        isSwitching = false;
        switchDelayCounter = 0;
        leftQueueArrivalTimes.clear();
        rightQueueArrivalTimes.clear();
        dynamicTotalWait = 0;
        dynamicServedCount = 0;

        // Reset Fixed States
        fixedLeftQ = 0;
        fixedRightQ = 0;
        fixedLeftQueueArrivalTimes.clear();
        fixedRightQueueArrivalTimes.clear();
        fixedTotalWait = 0;
        fixedServedCount = 0;

        tickCounter = 0;
        isFinished = false;
        lastServedLog = "None";

        Map<String, Object> response = new HashMap<>();
        response.put("lambdaLeft", lambdaLeft);
        response.put("lambdaRight", lambdaRight);
        response.put("thresholdLeft", thresholdLeft);
        response.put("thresholdRight", thresholdRight);
        return response;
    }

    @GetMapping("/tick")
    public Map<String, Object> simulationTick() {
        Map<String, Object> status = new HashMap<>();

        if (isFinished) {
            status.put("leftQ", leftQ);
            status.put("rightQ", rightQ);
            status.put("leftLight", "RED");
            status.put("rightLight", "RED");
            status.put("lastServedWait", lastServedLog);
            status.put("log", "STOPPED");
            
            status.put("fixedLeftQ", fixedLeftQ);
            status.put("fixedRightQ", fixedRightQ);
            status.put("dynamicAvgWait", getDynamicAvgWait());
            status.put("fixedAvgWait", getFixedAvgWait());
            status.put("improvement", getImprovementPercentage());
            return status;
        }

        tickCounter++; 
        if (tickCounter >= 30) {
            isFinished = true;
        }

        String logMessage = "Time: " + tickCounter + "s | ";

        // Determine arrivals (Same random decisions used for both systems for a fair comparison)
        boolean leftArrived = random.nextDouble() < lambdaLeft;
        boolean rightArrived = random.nextDouble() < lambdaRight;

        if (leftArrived) {
            // Dynamic Queue
            leftQ++;
            leftQueueArrivalTimes.add(tickCounter);
            // Fixed Queue
            fixedLeftQ++;
            fixedLeftQueueArrivalTimes.add(tickCounter);
            
            logMessage += "-> [LEFT] Arrived. ";
        }
        if (rightArrived) {
            // Dynamic Queue
            rightQ++;
            rightQueueArrivalTimes.add(tickCounter);
            // Fixed Queue
            fixedRightQ++;
            fixedRightQueueArrivalTimes.add(tickCounter);
            
            logMessage += "-> [RIGHT] Arrived. ";
        }

        // ==========================================
        // 1. DYNAMIC SIMULATION SERVICE LOGIC
        // ==========================================
        if (isSwitching) {
            switchDelayCounter++;
            if (switchDelayCounter >= 2) { 
                isSwitching = false;
                switchDelayCounter = 0;
                logMessage += "[+] Light switched to " + currentGreen + ". ";
            }
        } else {
            if (currentGreen.equals("LEFT") && leftQ > 0) {
                if (random.nextDouble() < MU) {
                    int arrivalTime = leftQueueArrivalTimes.poll();
                    int waitTime = tickCounter - arrivalTime;
                    leftQ--;
                    dynamicTotalWait += waitTime;
                    dynamicServedCount++;
                    lastServedLog = waitTime + "s";
                    logMessage += ">> [SERVICE] LEFT lane cleared. ";
                }
            } else if (currentGreen.equals("RIGHT") && rightQ > 0) {
                if (random.nextDouble() < MU) {
                    int arrivalTime = rightQueueArrivalTimes.poll();
                    int waitTime = tickCounter - arrivalTime;
                    rightQ--;
                    dynamicTotalWait += waitTime;
                    dynamicServedCount++;
                    lastServedLog = waitTime + "s";
                    logMessage += ">> [SERVICE] RIGHT lane cleared. ";
                }
            }
        }

        // Dynamic State Transition Rule
        if (!isSwitching) {
            if (currentGreen.equals("LEFT") && leftQ == 0 && rightQ > 0) {
                isSwitching = true;
                currentGreen = "RIGHT";
            } else if (currentGreen.equals("RIGHT") && rightQ == 0 && leftQ > 0) {
                isSwitching = true;
                currentGreen = "LEFT";
            }
        }

        // ==========================================
        // 2. FIXED-TIME SIMULATION SERVICE LOGIC (14s / 14s)
        // ==========================================
        // Decides green light based on 14-second rotation: 
        // Ticks 1-14: LEFT green, Ticks 15-28: RIGHT green, Ticks 29+: LEFT green
        String fixedGreen = (((tickCounter - 1) / 14) % 2 == 0) ? "LEFT" : "RIGHT";
        
        if (fixedGreen.equals("LEFT") && fixedLeftQ > 0) {
            if (random.nextDouble() < MU) {
                int arrivalTime = fixedLeftQueueArrivalTimes.poll();
                fixedLeftQ--;
                fixedTotalWait += (tickCounter - arrivalTime);
                fixedServedCount++;
            }
        } else if (fixedGreen.equals("RIGHT") && fixedRightQ > 0) {
            if (random.nextDouble() < MU) {
                int arrivalTime = fixedRightQueueArrivalTimes.poll();
                fixedRightQ--;
                fixedTotalWait += (tickCounter - arrivalTime);
                fixedServedCount++;
            }
        }

        // Prepare response
        String lC, rC;
        if (isSwitching) {
            lC = currentGreen.equals("RIGHT") ? "YELLOW" : "RED";
            rC = currentGreen.equals("LEFT") ? "YELLOW" : "RED";
        } else {
            lC = currentGreen.equals("LEFT") ? "GREEN" : "RED";
            rC = currentGreen.equals("RIGHT") ? "GREEN" : "RED";
        }

        status.put("leftQ", leftQ);
        status.put("rightQ", rightQ);
        status.put("leftLight", lC);
        status.put("rightLight", rC);
        status.put("lastServedWait", lastServedLog);
        status.put("log", logMessage);

        // Fixed simulation stats to sync UI
        status.put("fixedLeftQ", fixedLeftQ);
        status.put("fixedRightQ", fixedRightQ);
        
        // Cumulative calculations
        status.put("dynamicAvgWait", getDynamicAvgWait());
        status.put("fixedAvgWait", getFixedAvgWait());
        status.put("improvement", getImprovementPercentage());

        return status;
    }

    private double getDynamicAvgWait() {
        return dynamicServedCount == 0 ? 0.0 : (double) dynamicTotalWait / dynamicServedCount;
    }

    private double getFixedAvgWait() {
        return fixedServedCount == 0 ? 0.0 : (double) fixedTotalWait / fixedServedCount;
    }

    private double getImprovementPercentage() {
        double dAvg = getDynamicAvgWait();
        double fAvg = getFixedAvgWait();
        if (fAvg == 0.0) return 0.0;
        // Calculation: ((Fixed Wait - Dynamic Wait) / Fixed Wait) * 100
        return ((fAvg - dAvg) / fAvg) * 100.0;
    }
}