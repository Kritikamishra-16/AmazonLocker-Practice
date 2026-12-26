import javax.swing.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.TimeUnit;

enum Size{
    SMALL,
    MEDIUM,
    LARGE
}

enum PackageType{
    DELIVERY,
    RETURN
}

enum LockerStatus{
    RESERVED, // already allocated to some package
    AVAILABLE,
    OCCUPIED
}

enum AllocationType{
    FIRST_AVAILABLE,
    SIZE_BASED
}

class User{
    String userId;
    String name;
    String phoneNo;

    public User(String userId, String name, String phoneNo) {
        this.userId = userId;
        this.name = name;
        this.phoneNo = phoneNo;
    }
}


class Package{
    String packageId;
    Size size;
    User user;
    PackageType packageType;

    public Package(String packageId, Size size, User user, PackageType packageType) {
        this.packageId = packageId;
        this.size = size;
        this.user = user;
        this.packageType = packageType;
    }
}

class Locker{
    String lockerId;
    Size size;
    Package storedPackage;
    long occupiedAt;
    LockerStatus status;

    public Locker(String lockerId, Size size) {
        this.lockerId = lockerId;
        this.size = size;
        this.status = LockerStatus.AVAILABLE;
    }

    boolean canFit(Package incomingPackage){
        if (size.ordinal()>=incomingPackage.size.ordinal()) return true;
        return false;
    }

    void reserveLocker(Package incomingPackage){
        if (status!= LockerStatus.AVAILABLE || !canFit(incomingPackage)){
            throw new IllegalStateException("Locker unavailable or cannot fit the incoming package");
        }
        storedPackage = incomingPackage;
        status = LockerStatus.RESERVED;
    }

    void deposite(){
        if (!status.equals(LockerStatus.RESERVED)){
            throw new IllegalStateException("Locker not reserved");
        }
        status = LockerStatus.OCCUPIED;
        occupiedAt = System.currentTimeMillis();
    }

    void vacate(){
        storedPackage = null;
        status= LockerStatus.AVAILABLE;
        occupiedAt = 0L;
    }

}


class Otp{
    String value;
    long expiresAt; //when this otp will be expired

    public Otp(String value) {
        this.value = value;
        this.expiresAt = System.currentTimeMillis() + (3 * 24 * 60 *60 *1000); //Expiry 3 days from now
    }

    boolean isExpired(){
        return System.currentTimeMillis()>=expiresAt;
    }

}

/*
Singleton: static - belongs to class, final - so that it cannot be modified
private constructor so that no one can make another instance of this class
getInstance() - returns the already-created object since external classes cannot call the constructor
 */
class OtpService{
    //Eager Initialization Singleton
    public static final OtpService instance = new OtpService();
    private OtpService(){};
    public static OtpService getInstance(){
        return instance;
    }

    SecureRandom random = new SecureRandom();
    Map<String, Otp> otpMap = new HashMap<>();

     synchronized String generateOtp(String lockerId){
        //generating a random integer between 0 and 999999 using SecureRandom.
        // then using String.format("%06d", ...) to convert it into a 6-digit OTP by
        // adding leading zeros wherever required
        String value = String.format("%06d", random.nextInt(1000000));
        otpMap.put(lockerId, new Otp(value));
        return value;
    }

    synchronized boolean validateOtp(String lockerId, String value){
        Otp otp = otpMap.get(lockerId);
        if (otp == null || otp.isExpired())
            return false;

        if (!otp.value.equals(value))
            return false;

        otpMap.remove(lockerId);
        return true;
    }

    synchronized void invalidateOtp(String lockerId){
        otpMap.remove(lockerId);
    }
}

//Singleton
class LockerService{
    public static LockerService instance;
    private LockerService(Map<String, Locker> lockers, AllocationType type){
        this.lockers = lockers;
        this.allocationStrategy = LockerAllocationFactory.getLockerAllocationStrategy(type);
    };
    public static synchronized LockerService getInstance(Map<String, Locker> lockers, AllocationType type){
        if (instance == null){
            instance = new LockerService(lockers, type);
        }
        return instance;
    }

    Map<String, Locker> lockers = new HashMap<>();
    LockerAllocationStrategy allocationStrategy;
    OtpService otpService = OtpService.getInstance();

    // allocate locker
    synchronized Locker allocateLocker(Package incomingPackage){

        // Prevent duplicate allocation for an already allocated package
        for (Locker locker: lockers.values()){
            if (locker.storedPackage!=null  && locker.storedPackage.packageId.equals(incomingPackage.packageId))
                return locker;
        }

        Locker allocatedLocker = allocationStrategy.allocate(new ArrayList<>(lockers.values()), incomingPackage);
        if (allocatedLocker!=null) {
            allocatedLocker.reserveLocker(incomingPackage);
        }
        return allocatedLocker;
    }

    // Deposite Package
    synchronized String depositePackage(String lockerId){
        Locker locker = lockers.get(lockerId);
        if (locker==null) throw new IllegalStateException("Locker not found");
        locker.deposite();

        //generate otp
        String otpValue = otpService.generateOtp(lockerId);
        if (locker.storedPackage.packageType.equals(PackageType.DELIVERY)){
            System.out.println("Otp sent to customer");
        } else {
            System.out.println("Otp sent to delivery partner");
        }
        return otpValue;
    }

    // Pickup Package
    synchronized Package pickupPackage(String lockerId, String otpValue){
        Locker locker = lockers.get(lockerId);
        if (locker == null || !locker.status.equals(LockerStatus.OCCUPIED)){
            throw new IllegalStateException("Pkg not available");
        }
        if (!otpService.validateOtp(lockerId, otpValue)){
            throw new IllegalStateException("Invalid or expired otp");
        }
        Package pkg = locker.storedPackage;
        locker.vacate();
        return pkg;
    }

    // Force Vacate Locker
    private boolean isOverdue(Locker locker){
        if (locker.status.equals(LockerStatus.OCCUPIED) && (System.currentTimeMillis() - locker.occupiedAt >= TimeUnit.DAYS.toMillis(3)))
            return true;
        return false;
    }

    synchronized void forceVacate(String lockerId){
        Locker locker = lockers.get(lockerId);
        if (locker == null || !isOverdue(locker)){
            return;
        }
        otpService.invalidateOtp(lockerId);
        locker.vacate();
    }

}


interface LockerAllocationStrategy{
    Locker allocate(List<Locker> lockers, Package incomingPackage);
}

class FirstAvailableAllocationStrategy implements LockerAllocationStrategy{

    @Override
    public Locker allocate(List<Locker> lockers, Package incomingPackage) {
        for (Locker locker: lockers){
            if (locker.status.equals(LockerStatus.AVAILABLE) && locker.canFit(incomingPackage)){
                return locker;
            }
        }
        return null;
    }
}

class SizeBasedAllocationStrategy implements LockerAllocationStrategy{

    @Override
    public Locker allocate(List<Locker> lockers, Package incomingPackage) {
        Locker locker = null;
        for (Locker l:lockers){
            if (l.status.equals(LockerStatus.AVAILABLE) && l.canFit(incomingPackage)){
                if (locker == null || (locker.size.ordinal()>l.size.ordinal())){
                    locker =l;
                }
            }
        }
        return  locker;
    }
}


class LockerAllocationFactory{
    static LockerAllocationStrategy getLockerAllocationStrategy(AllocationType type){
        if (type.equals(AllocationType.FIRST_AVAILABLE)){
            return new FirstAvailableAllocationStrategy();
        }else{
            return new SizeBasedAllocationStrategy();
        }
    }
}


public class Main{
    public static void main(String []args){
        User user1= new User("u1", "kritika", "4567899875");
        User user2 = new User("u2", "adarsh", "5678904356");

        Package p1 = new Package("p1", Size.LARGE, user1, PackageType.DELIVERY);
        Package p2 = new Package("p2", Size.LARGE, user2, PackageType.DELIVERY);

        Locker l1 = new Locker("l1", Size.SMALL);
        Locker l2 = new Locker("l2", Size.MEDIUM);
        Locker l3 = new Locker("l3", Size.LARGE);
        Map<String, Locker> lockers = new HashMap<>();
        lockers.put("l1", l1);
        lockers.put("l2", l2);
        lockers.put("l3", l3);

        LockerService lockerService = LockerService.getInstance(lockers, AllocationType.SIZE_BASED);
        Locker allocatedLocker1 = lockerService.allocateLocker(p1);
        if (allocatedLocker1 == null)
            System.out.println("No suitable locker available");

        Locker allocatedLocker2 = lockerService.allocateLocker(p2);
        if (allocatedLocker2 == null)
            System.out.println("No suitable locker available");

        if (allocatedLocker1 != null) {
            System.out.println("Allocated: " + allocatedLocker1.lockerId);
            String otpValue = lockerService.depositePackage(allocatedLocker1.lockerId);
            Package pkg = lockerService.pickupPackage(allocatedLocker1.lockerId, otpValue);
            System.out.println("Collected: " + pkg.packageId);
            System.out.println("Locker status: " + allocatedLocker1.status);
        }

    }
}


/*
Q1. What happens if two threads try to allocate the same locker simultaneously?
I have synchronized the allocateLocker() method. Therefore, locker selection and reservation happen
within the same critical section, preventing double allocation.
My current implementation uses coarse-grained locking. Every synchronized instance method
 acquires the monitor lock of the same LockerService object.
Consequently, even if two threads are operating on completely different lockers,
 they cannot execute these methods simultaneously.
This guarantees consistency under service-controlled access but
reduces concurrency and throughput.
I can improve this by introducing fine-grained locking at the individual locker level.
=>Instead of maintaining a single lock at the service level, I would associate
 an independent ReentrantLock with each locker.Fine grained locking -> ReentrantLock in Locker class

code: LockerService class
final ReentrantLock lock = new ReentrantLock();
..
boolean tryReserve(Package incomingPackage) {
    lock.lock();

    try {
        if (status != LockerStatus.AVAILABLE
                || !canFit(incomingPackage)) {
            return false;
        }

        storedPackage = incomingPackage;
        status = LockerStatus.RESERVED;

        return true;

    } finally {
        lock.unlock();
    }
}

 */



























