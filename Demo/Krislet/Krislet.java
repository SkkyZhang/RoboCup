//
//	File:			Krislet.java
//	Author:		Krzysztof Langner
//	Date:			1997/04/28
//
//********************************************
//      Updated:               2008/03/01
//      By:               Edgar Acosta
//
//********************************************
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;


//***************************************************************************
//
//	This is main object class
//
//***************************************************************************
class Krislet implements SendCommand
{
    //===========================================================================
    // Initialization member functions

    //---------------------------------------------------------------------------
    // The main appllication function.
    // Command line format:
    //
    // krislet [-parameter value]
    //
    // Parameters:
    //
    //	host (default "localhost")
    //		The host name can either be a machine name, such as "java.sun.com" 
    //		or a string representing its IP address, such as "206.26.48.100."
    //
    //	port (default 6000)
    //		Port number for communication with server
    //
    //	team (default Kris)
    //		Team name. This name can not contain spaces.
    //
    //	
    public static void main(String a[])	
	throws SocketException, IOException
    {
	String	hostName = new String("");
	int			port = 6000;
	String	team = new String("Krislet3");
        boolean goalie = false;
	
	try
	    {
		// First look for parameters
		for( int c = 0 ; c < a.length ; c += 2 )
		    {
			if( a[c].compareTo("-host") == 0 )
			    {
				hostName = a[c+1];
			    }
			else if( a[c].compareTo("-port") == 0 )
			    {
				port = Integer.parseInt(a[c+1]);
			    }
			else if (a[c].equals("-goalie")) { goalie = Boolean.parseBoolean(a[c+1]); }
			else if( a[c].compareTo("-team") == 0 )
			    {
				team = a[c+1];
			    }
			else
			    {
				throw new Exception();
			    }
		    }
	    }
	catch(Exception e)
	    {
		System.err.println("");
		System.err.println("USAGE: krislet [-parameter value]");
		System.err.println("");
		System.err.println("    Parameters  value        default");
		System.err.println("   ------------------------------------");
		System.err.println("    host        host_name    localhost");
		System.err.println("    port        port_number  6000");
		System.err.println("    team        team_name    Kris");
		System.err.println("");
		System.err.println("    Example:");
		System.err.println("      krislet -host www.host.com -port 6000 -team Poland");
		System.err.println("    or");
		System.err.println("      krislet -host 193.117.005.223");
		return;
	    }

	Krislet player = new Krislet(InetAddress.getByName(hostName),
				     port, team, goalie);

	// enter main loop
	player.mainLoop();							
    }  

    //---------------------------------------------------------------------------
    // This constructor opens socket for  connection with server
    public Krislet(InetAddress host, int port, String team) 
	throws SocketException
    {
        this(host, port, team, false);
    }

    public Krislet(InetAddress host, int port, String team, boolean goalie)
        throws SocketException
    {
        m_goalie = goalie;
	m_socket = new DatagramSocket();
	m_host = host;
	m_port = port;
	m_team = team;
	m_playing = true;
    }
																 
    //---------------------------------------------------------------------------
    // Close the socket to the server
    public void close()
    {
        m_socket.close();
    }


    //===========================================================================
    // Protected member functions

    //---------------------------------------------------------------------------
    // This is main loop for player
    protected void mainLoop() throws IOException
    {
	byte[] buffer = new byte[MSG_SIZE];
	DatagramPacket packet = new DatagramPacket(buffer, MSG_SIZE);

        try {
            // Bound initial registration so a missing server does not hang forever.
            m_socket.setSoTimeout(5000);
            init();
            m_socket.receive(packet);
            m_port = packet.getPort();
            parseInitCommand(new String(packet.getData(), 0, packet.getLength(),
                                        java.nio.charset.StandardCharsets.US_ASCII).replace("\0", ""));
            m_socket.setSoTimeout(1000);
            while (m_playing) {
                String message = receive();
                if (message == null) continue;
                try {
                    parseSensorInformation(message);
                } catch (RuntimeException bad) {
                    // One bad message must not stop the player
                    System.err.println("Ignored message (" + bad + "): " + message);
                }
            }
        } finally {
            if (m_brain instanceof AutoCloseable controller) {
                try { controller.close(); } catch (Exception ignored) { }
            }
            close();
        }
    }


    //===========================================================================
    // Implementation of SendCommand Interface

    //---------------------------------------------------------------------------
    // This function sends move command to the server
    public void move(double x, double y)
    {
	send("(move " + Double.toString(x) + " " + Double.toString(y) + ")");
    }

    //---------------------------------------------------------------------------
    // This function sends turn command to the server
    public void turn(double moment)
    {
	send("(turn " + Double.toString(moment) + ")");
    }

    public void turn_neck(double moment)
    {
	send("(turn_neck " + Double.toString(moment) + ")");
    }

    //---------------------------------------------------------------------------
    // This function sends dash command to the server
    public void dash(double power)
    {
	send("(dash " + Double.toString(power) + ")");
    }

    //---------------------------------------------------------------------------
    // This function sends kick command to the server
    public void dash(double power, double direction) {
        if (Math.abs(direction) < 0.001) dash(power);
        else send("(dash " + power + " " + direction + ")");
    }

    public void tackle(double power) { send("(tackle " + power + ")"); }

    public void catchBall(double direction) { send("(catch " + direction + ")"); }

    public void kick(double power, double direction)
    {
	send("(kick " + Double.toString(power) + " " + Double.toString(direction) + ")");
    }

    //---------------------------------------------------------------------------
    // This function sends say command to the server
    public void say(String message)
    {
	send("(say " + message + ")");
    }

    //---------------------------------------------------------------------------
    // This function sends chage_view command to the server
    public void changeView(String angle, String quality)
    {
	send("(change_view " + angle + " " + quality + ")");
    }

    //---------------------------------------------------------------------------
    // This function sends bye command to the server
    public void bye()
    {
	m_playing = false;
        send("(bye)");
        m_socket.close(); // Unblock the receiver when the reasoner stops.
    }

    //---------------------------------------------------------------------------
    // This function parses initial message from the server
    protected void parseInitCommand(String message)
	throws IOException
    {
	Matcher m = Pattern.compile("^\\(init\\s(\\w)\\s(\\d{1,2})\\s(\\w+?)\\).*$").matcher(message);
	if(!m.matches())
	    {
		throw new IOException(message);
	    }

        char side = m.group(1).charAt(0);
        int number = Integer.parseInt(m.group(2));
        String mode = m.group(3);
        if (System.getProperty("robocup.controller", "jason").equals("legacy")) {
            m_brain = new Brain(this, m_team, side, number, mode);
        } else {
            try {
                m_brain = new JasonBrain(this, m_team, side, number, mode, m_goalie);
                // Start with enough field of view to acquire landmarks and teammates.
                // ASL switches to fast narrow vision only for a localised close threat.
            } catch (Exception exception) {
                throw new IOException("Unable to initialize the Jason controller", exception);
            }
        }
    }



    //===========================================================================
    // Here comes collection of communication function
    //---------------------------------------------------------------------------
    // This function sends initialization command to the server
    private void init()
    {
	send("(init " + m_team + " (version 14)" + (m_goalie ? " (goalie)" : "") + ")");
    }

    //---------------------------------------------------------------------------
    // This function parses sensor information
    private void parseSensorInformation(String message)
    {
	// First check kind of information
	Matcher m=message_pattern.matcher(message);
	if(!m.matches())
	    {
		// Unknown message: skip it, never stop the player
		System.err.println("Ignored message: " + message);
		return;
	    }
	if( m.group(1).compareTo("see") == 0 )
	    {
		VisualInfo	info = new VisualInfo(message);
		try {
		    info.parse();
		} catch (IOException bad) {
		    System.err.println("Ignored see message: " + message);
		    return;
		}
		m_brain.see(info);
	    }
        else if (m.group(1).equals("sense_body")) {
            m_brain.senseBody(message);
        }
        else if (m.group(1).equals("server_param")) {
            m_brain.serverParameters(message);
        }
	else if( m.group(1).compareTo("hear") == 0 )
	    parseHear(message);
    }


    //---------------------------------------------------------------------------
    // This function parses hear information
    private void parseHear(String message)
    {
	// (hear Time referee Mode), (hear Time Dir our Unum "msg"), (hear Time Dir opp), ...
	Matcher m=hear_pattern.matcher(message);
	if(!m.matches())
	    {
		System.err.println("Ignored hear message: " + message);
		return;
	    }
	int time = Integer.parseInt(m.group(1));
	String sender = m.group(2);
	String uttered = m.group(3);
	if( sender.equals("referee") )
	    m_brain.hear(time,uttered);
	else if( sender.matches("-?\\d+(?:\\.\\d+)?") ) {
            // Only server-labelled own-team messages may influence coordination.
            Matcher teammate = Pattern.compile("^our\\s+(\\d+)\\s+\"([^\"]*)\"$").matcher(uttered);
            if (teammate.matches()) {
                m_brain.hearTeammate(time, Integer.parseInt(teammate.group(1)), teammate.group(2));
            } else if (!uttered.startsWith("our ") && !uttered.startsWith("opp")) {
                m_brain.hear(time, (int)Double.parseDouble(sender), uttered);
            }
        }
	// self and coach messages are not used
    }


    //---------------------------------------------------------------------------
    // This function sends via socket message to the server
    private void send(String message)
    {
	byte[] buffer = Arrays.copyOf(message.getBytes(),MSG_SIZE);
	try{
	    DatagramPacket packet = new DatagramPacket(buffer, MSG_SIZE, m_host, m_port);
	    m_socket.send(packet);
	}
	catch(IOException e){
	    System.err.println("socket sending error " + e);
	}

    }

    //---------------------------------------------------------------------------

    // This function waits for new message from server
    private String receive() throws IOException
    {
        byte[] buffer = new byte[MSG_SIZE];
        DatagramPacket packet = new DatagramPacket(buffer, MSG_SIZE);
        try {
            m_socket.receive(packet);
            return new String(packet.getData(), 0, packet.getLength(),
                              java.nio.charset.StandardCharsets.US_ASCII).replace("\0", "");
        } catch (SocketTimeoutException exception) {
            return null;
        } catch (SocketException exception) {
            if (!m_playing) return null;
            throw exception;
        }
    }

				
								 
    //===========================================================================
    // Private members
    // class members
    private DatagramSocket	m_socket;		// Socket to communicate with server
    private InetAddress		m_host;			// Server address
    private int			m_port;			// server port
    private String		m_team;
    private final boolean m_goalie;			// team name
    private SensorInput		m_brain;		// input for sensor information
    private volatile boolean    m_playing;              // controls the MainLoop
    private Pattern message_pattern = Pattern.compile("^\\((\\w+?)\\s.*", Pattern.DOTALL);
    // sender is "referee", "self", a coach name, or a signed direction such as -30
    private Pattern hear_pattern = Pattern.compile("^\\(hear\\s+(\\d+)\\s+(\\S+)\\s+(.*)\\)\\s*$", Pattern.DOTALL);
    //private Pattern coach_pattern = Pattern.compile("coach");
    // constants
    private static final int	MSG_SIZE = 4096;	// Size of socket buffer

}
